package com.rabi.matrimony.dto.response;

public record VerificationStatus(boolean phoneRequired, boolean phoneVerified, String maskedPhone, boolean demoPhone,
              boolean demo, boolean smsAvailable, boolean identityAvailable, String identityStatus,
              boolean emailVerified) {}
