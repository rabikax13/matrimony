#!/usr/bin/env python3
"""Request and verify Matrimony OTPs through a local Mailpit inbox."""

import argparse
import getpass
import http.cookiejar
import json
import os
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path


class LocalOnly(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *_args, **_kwargs):
        raise RuntimeError("Unexpected redirect. Use the local API and Mailpit URLs directly.")


def local_url(value):
    url = urllib.parse.urlsplit(value)
    if (url.scheme not in ("http", "https") or url.hostname not in ("localhost", "127.0.0.1", "::1")
            or url.path not in ("", "/") or any((url.username, url.password, url.query, url.fragment))):
        raise argparse.ArgumentTypeError("Use a loopback HTTP(S) URL, such as http://127.0.0.1:8080.")
    return value.rstrip("/")


def request(opener, base, path, body=None, headers=None):
    headers = {"Accept": "application/json", **(headers or {})}
    data = None
    if body is not None:
        headers["Content-Type"] = "application/json"
        data = json.dumps(body).encode()
    call = urllib.request.Request(base + path, data=data, headers=headers)
    try:
        with opener.open(call, timeout=5) as response:
            raw = response.read()
            return json.loads(raw) if raw else None
    except urllib.error.HTTPError as error:
        try:
            details = json.loads(error.read())
        except (ValueError, UnicodeError):
            details = {}
        message = details.get("message") or error.reason
        fields = [text for messages in details.get("fieldErrors", {}).values() for text in messages]
        if fields:
            message = " ".join(fields)
        if error.code == 429 and error.headers.get("Retry-After"):
            message += f" Retry in {error.headers['Retry-After']} seconds."
        raise RuntimeError(f"{path}: HTTP {error.code}. {message}") from None
    except urllib.error.URLError as error:
        raise RuntimeError(f"Could not reach {base}: {error.reason}") from None


def matching_messages(opener, base, email, subject):
    path = "/api/v1/search?" + urllib.parse.urlencode({"query": f"to:{email}", "limit": 50})
    inbox = request(opener, base, path)
    return [
        message["ID"] for message in inbox.get("messages", [])
        if message.get("Subject") == subject
        and any(item.get("Address", "").casefold() == email.casefold() for item in message.get("To", []))
    ]


def wait_for_code(opener, base, email, subject, excluded, seconds):
    deadline = time.monotonic() + seconds
    while True:
        for identity in matching_messages(opener, base, email, subject):
            if identity in excluded:
                continue
            page = request(opener, base, "/api/v1/message/" + urllib.parse.quote(identity, safe=""))
            code = re.search(r"\b([0-9]{6})\b", page.get("Text", ""))
            if not code:
                raise RuntimeError("The latest matching message doesn't contain a six-digit code.")
            return code.group(1)
        if time.monotonic() >= deadline:
            raise RuntimeError(
                "No matching OTP arrived. Check the IPv4 Mailpit inbox, the 60-second resend cooldown, "
                "and whether the email is verified for login. Use --verify-only for a code already in Mailpit."
            )
        time.sleep(min(1, max(0, deadline - time.monotonic())))


def save_cookies(jar, path):
    # Exclusive creation prevents accidentally replacing an existing cookie file.
    descriptor = os.open(path, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
    os.close(descriptor)
    try:
        for cookie in jar:
            if cookie.expires is None:
                # curl's Netscape cookie format represents session cookies with 0.
                cookie.expires = 0
        jar.save(path, ignore_discard=True, ignore_expires=True)
    except OSError:
        path.unlink(missing_ok=True)
        raise


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("action", choices=("signup", "login"))
    parser.add_argument("--email", required=True, help="Use a fake address, such as otp-demo@example.com.")
    parser.add_argument("--backend", type=local_url, default="http://127.0.0.1:8080")
    parser.add_argument("--mailpit", type=local_url, default="http://127.0.0.1:8025")
    parser.add_argument("--wait", type=int, default=20, metavar="SECONDS")
    parser.add_argument("--verify-only", action="store_true", help="Use the newest matching mail already in the inbox.")
    parser.add_argument("--accept-notice", action="store_true",
                        help="Accept that email is used for verification/sign-in and signup IP and access logs are kept for security.")
    parser.add_argument("--confirm-marriage-intent", action="store_true", help="Confirm that you are here to seek marriage.")
    parser.add_argument("--cookie-jar", type=Path, help="Save the authenticated session in a new private cookie file for curl.")
    args = parser.parse_args()
    email = args.email.strip().lower()
    if not re.fullmatch(r"[^\s@]+@[^\s@]+", email):
        parser.error("Enter a valid email address.")
    if args.wait < 0:
        parser.error("--wait must be zero or more.")
    if args.action == "signup" and not args.verify_only and not (args.accept_notice and args.confirm_marriage_intent):
        parser.error("Signup requires --accept-notice and --confirm-marriage-intent. Read their descriptions in --help.")
    if args.cookie_jar and args.cookie_jar.exists():
        parser.error("--cookie-jar requires a new file path.")

    cookies = http.cookiejar.MozillaCookieJar()
    backend = urllib.request.build_opener(urllib.request.ProxyHandler({}), LocalOnly(),
                                           urllib.request.HTTPCookieProcessor(cookies))
    mailbox = urllib.request.build_opener(urllib.request.ProxyHandler({}), LocalOnly())
    subject = f"Your Matrimony {'login' if args.action == 'login' else 'verification'} code"

    try:
        excluded = set()
        if not args.verify_only:
            excluded = set(matching_messages(mailbox, args.mailpit, email, subject))
            csrf = request(backend, args.backend, "/api/auth/csrf")
            headers = {csrf["headerName"]: csrf["token"]}
            if args.action == "signup":
                request(backend, args.backend, "/api/auth/signup",
                        {"email": email, "consentAccepted": True, "marriageIntentConfirmed": True,
                         "consentVersion": "signup-v1"}, headers)
            else:
                request(backend, args.backend, "/api/auth/login", {"email": email}, headers)
        print("Looking for the matching Mailpit message…", flush=True)
        code = wait_for_code(mailbox, args.mailpit, email, subject, excluded, args.wait)
        csrf = request(backend, args.backend, "/api/auth/csrf")
        verify_path = "/api/auth/verify-otp" if args.action == "signup" else "/api/auth/login/verify-otp"
        result = request(backend, args.backend, verify_path, {"email": email, "code": code},
                         {csrf["headerName"]: csrf["token"]})
        if result and result.get("next") == "ADMIN_TOTP":
            if not sys.stdin.isatty():
                raise RuntimeError("Administrator login needs an interactive terminal for the authenticator code.")
            authenticator = getpass.getpass("Authenticator code: ").strip()
            csrf = request(backend, args.backend, "/api/auth/csrf")
            request(backend, args.backend, "/api/auth/admin/verify-totp", {"code": authenticator},
                    {csrf["headerName"]: csrf["token"]})
        session = request(backend, args.backend, "/api/auth/session")
        print(f"Signed in as {session['role']} (account {session['accountId']}).")
        if args.cookie_jar:
            save_cookies(cookies, args.cookie_jar)
            print(f"Session saved to {args.cookie_jar}. Keep this file private.")
    except (RuntimeError, OSError, ValueError, KeyError) as error:
        print(f"OTP workflow failed: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
