package com.rabi.matrimony.service;

import com.rabi.matrimony.dto.response.MatchComparison;
import com.rabi.matrimony.dto.response.MatchDirection;
import com.rabi.matrimony.dto.response.MatchCriterion;
import com.rabi.matrimony.constants.Gender;

import com.rabi.matrimony.dto.response.PartnerPreferencesResponse;
import com.rabi.matrimony.dto.request.ProfileRequest;

import org.springframework.stereotype.Service;

import java.util.List;
import java.util.stream.Stream;

@Service
public class MatchScoreService {

    public Integer score(PartnerPreferencesResponse preferences, Candidate candidate) {
        var result = explain(preferences, candidate);
        return result == null ? null : result.percent();
    }

    private MatchDirection explain(PartnerPreferencesResponse preferences, Candidate candidate) {
        if (preferences == null) return null;

        var criteria = Stream.of(
                        new MatchCriterion("Gender", preferences.preferredGender() == null ? null : preferences.preferredGender() == candidate.gender()),
                        new MatchCriterion("Age", rangeMatch(candidate.age(), preferences.minAge(), preferences.maxAge())),
                        new MatchCriterion("Height", rangeMatch(candidate.heightCm(), preferences.minHeightCm(), preferences.maxHeightCm())),
                        new MatchCriterion("City", textMatch(candidate.city(), preferences.preferredCity())),
                        new MatchCriterion("Education", textMatch(candidate.education(), preferences.preferredEducation())),
                        new MatchCriterion("Marital status", textMatch(candidate.maritalStatus(), preferences.preferredMaritalStatus())))
                .filter(criterion -> criterion.matches() != null).toList();
        if (criteria.isEmpty()) return null;
        int matched = (int) criteria.stream().filter(MatchCriterion::matches).count();
        return new MatchDirection((int) Math.round(100.0 * matched / criteria.size()), matched, criteria);
    }

    public MatchComparison compare(PartnerPreferencesResponse viewerPreferences, Candidate target,
                       PartnerPreferencesResponse targetPreferences, Candidate viewer) {
        var yours = explain(viewerPreferences, target);
        var theirs = explain(targetPreferences, viewer);
        Integer percent = null;
        if (yours != null && theirs != null) {
            percent = (int) Math.round(50.0 * ((double) yours.matched() / yours.criteria().size()
                    + (double) theirs.matched() / theirs.criteria().size()));
        }
        return new MatchComparison(percent, yours, theirs);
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

    public record Candidate(Gender gender, int age, int heightCm,
                     String city, String education, String maritalStatus) {
    }
}
