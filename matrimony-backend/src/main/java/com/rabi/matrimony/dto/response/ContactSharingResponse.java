package com.rabi.matrimony.dto.response;

public record ContactSharingResponse(boolean yourPhoneReady, boolean theirPhoneReady, boolean youAgreed, boolean theyAgreed,
             ContactAgreement email, boolean plusActive) {}
