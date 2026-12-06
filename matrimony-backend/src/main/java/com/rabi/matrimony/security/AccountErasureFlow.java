package com.rabi.matrimony.security;

import com.rabi.matrimony.service.AccountErasureService;
import com.rabi.matrimony.utils.SecurityUtil;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Service;

@Service
public class AccountErasureFlow {

    private final AccountErasureService erasure;
    private final AccountSessionService sessions;

    AccountErasureFlow(AccountErasureService erasure, AccountSessionService sessions) {
        this.erasure = erasure;
        this.sessions = sessions;
    }

    public void eraseCurrentAccount(HttpServletRequest request, HttpServletResponse response) {
        erasure.erase(SecurityUtil.getCurrentAccountId());
        sessions.clear(request, response);
    }
}
