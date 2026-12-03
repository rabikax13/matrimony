package com.rabi.matrimony;

import org.springframework.stereotype.Service;

import java.util.Objects;
import java.util.stream.Stream;

@Service
class MatchScoreService {

    Integer score(PartnerPreferences preferences, Candidate candidate) {
        if (preferences == null) {
            return null;
        }

        var matches = Stream.of(
                        preferences.preferredGender() == null ? null : preferences.preferredGender() == candidate.gender(),
                        rangeMatch(candidate.age(), preferences.minAge(), preferences.maxAge()),
                        rangeMatch(candidate.heightCm(), preferences.minHeightCm(), preferences.maxHeightCm()),
                        textMatch(candidate.city(), preferences.preferredCity()),
                        textMatch(candidate.education(), preferences.preferredEducation()),
                        textMatch(candidate.maritalStatus(), preferences.preferredMaritalStatus()))
                .filter(Objects::nonNull)
                .mapToInt(matchesPreference -> matchesPreference ? 1 : 0)
                .average();

        return matches.isPresent() ? (int) Math.round(100 * matches.getAsDouble()) : null;
    }

    private static Boolean rangeMatch(int value, Integer minimum, Integer maximum) {
        if (minimum == null && maximum == null) {
            return null;
        }
        return (minimum == null || value >= minimum) && (maximum == null || value <= maximum);
    }

    private static Boolean textMatch(String value, String preferred) {
        if (preferred == null || preferred.isBlank()) {
            return null;
        }
        return preferred.strip().equalsIgnoreCase(value.strip());
    }

    record Candidate(ProfileRequest.Gender gender, int age, int heightCm,
                     String city, String education, String maritalStatus) {
    }
}
