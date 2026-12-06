package com.rabi.matrimony.service;

import com.rabi.matrimony.dto.response.ApiError;
import com.rabi.matrimony.repository.ProfileRepository;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.UUID;

@Service
public class ApprovedMemberProfiles {

    private final ProfileRepository profiles;

    ApprovedMemberProfiles(ProfileRepository profiles) {
        this.profiles = profiles;
    }

    public UUID requireViewer(UUID accountId) {
        return profiles.findApprovedIdByAccount(accountId)
                .orElseThrow(() -> new ProfileService.ProfileFailure(HttpStatus.FORBIDDEN,
                        new ApiError("PROFILE_APPROVAL_REQUIRED",
                                "Your profile must be approved before you can search or use interests.", Map.of())));
    }

    public static ProfileService.ProfileFailure unavailable() {
        return new ProfileService.ProfileFailure(HttpStatus.NOT_FOUND,
                new ApiError("PROFILE_NOT_FOUND", "This profile is unavailable.", Map.of()));
    }
}
