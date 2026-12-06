package com.rabi.matrimony.dto.response;

public record ProfileDetail(ProfileSearchResponse.ProfileSummary profile, String aboutMe, InterestLink interest,
                         boolean shortlisted, MatchComparison compatibility, PoruthamResult porutham) {}
