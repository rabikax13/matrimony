export interface Session {
  accountId: string
  role: string
  phoneVerificationRequired: boolean
}

export interface ProfileProgress {
  fullName: string
  approvalStatus: 'DRAFT' | 'PENDING' | 'APPROVED' | 'REJECTED'
  reviewConfirmed: boolean
  moderationReason: 'PHOTO_REQUIRED' | 'DUPLICATE_PROFILE' | 'DUPLICATE_PHOTO' | null
}

interface ApiError {
  code?: string
  message?: string
  fieldErrors?: Record<string, string[]>
}

interface CsrfToken {
  headerName: string
  token: string
}

export class AuthError extends Error {
  readonly body: ApiError
  readonly status: number
  readonly retryAt: number | null

  constructor(body: ApiError, retryAfter: string | null, status: number) {
    super(status === 429 && retryAfter
      ? `Too many requests. Try again in ${retryAfter} seconds.`
      : body.message || ([502, 503, 504].includes(status)
        ? 'The Matrimony server is unavailable. Check that Spring Boot is running, then try again.'
        : 'The request failed. Please try again.'))
    this.body = body
    this.status = status
    const seconds = Number(retryAfter)
    this.retryAt = status === 429 && Number.isSafeInteger(seconds) && seconds > 0
      ? Date.now() + seconds * 1000
      : null
  }
}

export async function checkResponse(response: Response) {
  if (!response.ok) {
    const body: ApiError = await response.json().catch(() => ({}))
    throw new AuthError(body, response.headers.get('Retry-After'), response.status)
  }
}

export async function readSession(signal?: AbortSignal): Promise<Session | null> {
  const response = await fetch('/api/auth/session', { signal })
  if (response.status === 401) return null
  await checkResponse(response)
  return response.json()
}

export async function readProfileProgress(signal?: AbortSignal): Promise<ProfileProgress | null> {
  const response = await fetch('/api/profiles/me', { signal, cache: 'no-store' })
  if (response.status === 404) return null
  await checkResponse(response)
  return response.json()
}

export async function landingPage(session: Session, signal?: AbortSignal): Promise<string> {
  if (session.role === 'ADMIN') return '/admin/review'
  if (session.role !== 'MEMBER') return '/account'
  const profile = await readProfileProgress(signal).catch(() => null)
  if (profile?.approvalStatus !== 'APPROVED') return '/account'
  return new URLSearchParams(window.location.search).get('next') === 'interests' ? '/interests' : '/search'
}

type AuthAction = 'signup' | 'resend-otp' | 'verify-otp' | 'login' | 'login/verify-otp' | 'admin/verify-totp' | 'logout'

export type AuthContact = { email: string } | { mobile: string }

type AuthBody =
  | { code: string }
  | (AuthContact & { code?: string })
  | (AuthContact & { consentAccepted: boolean; marriageIntentConfirmed: boolean; consentVersion: string })

export async function postAuth(path: AuthAction, body?: AuthBody) {
  const headers = await csrfHeaders()
  if (body) headers.set('Content-Type', 'application/json')

  const response = await fetch('/api/auth/' + path, {
    method: 'POST',
    headers,
    body: body ? JSON.stringify(body) : undefined,
  })
  await checkResponse(response)
  return {
    retryAfter: Number(response.headers.get('Retry-After') ?? 0),
    demoMobile: response.headers.get('X-Matrimony-OTP-Delivery') === 'mailpit',
    needsAuthenticator: path === 'login/verify-otp' && response.status === 202,
  }
}


export async function csrfHeaders() {
  const response = await fetch('/api/auth/csrf', { cache: 'no-store' })
  await checkResponse(response)
  const { headerName, token }: CsrfToken = await response.json()
  return new Headers({ [headerName]: token })
}
