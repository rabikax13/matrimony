package com.rabi.matrimony;

import org.springframework.stereotype.Service;

import java.util.List;
import java.util.stream.Stream;

@Service
class MatchScoreService {

    Integer score(PartnerPreferences preferences, Candidate candidate) {
        var result = explain(preferences, candidate);
        return result == null ? null : result.percent();
    }

    private Direction explain(PartnerPreferences preferences, Candidate candidate) {
        if (preferences == null) return null;

        var criteria = Stream.of(
                        new Criterion("Gender", preferences.preferredGender() == null ? null : preferences.preferredGender() == candidate.gender()),
                        new Criterion("Age", rangeMatch(candidate.age(), preferences.minAge(), preferences.maxAge())),
                        new Criterion("Height", rangeMatch(candidate.heightCm(), preferences.minHeightCm(), preferences.maxHeightCm())),
                        new Criterion("City", textMatch(candidate.city(), preferences.preferredCity())),
                        new Criterion("Education", textMatch(candidate.education(), preferences.preferredEducation())),
                        new Criterion("Marital status", textMatch(candidate.maritalStatus(), preferences.preferredMaritalStatus())))
                .filter(criterion -> criterion.matches() != null).toList();
        if (criteria.isEmpty()) return null;
        int matched = (int) criteria.stream().filter(Criterion::matches).count();
        return new Direction((int) Math.round(100.0 * matched / criteria.size()), matched, criteria);
    }

    Comparison compare(PartnerPreferences viewerPreferences, Candidate target,
                       PartnerPreferences targetPreferences, Candidate viewer) {
        var yours = explain(viewerPreferences, target);
        var theirs = explain(targetPreferences, viewer);
        Integer percent = null;
        if (yours != null && theirs != null) {
            percent = (int) Math.round(50.0 * ((double) yours.matched() / yours.criteria().size()
                    + (double) theirs.matched() / theirs.criteria().size()));
        }
        return new Comparison(percent, yours, theirs);
    }

    record Criterion(String field, Boolean matches) {}
    record Direction(int percent, int matched, List<Criterion> criteria) {}
    record Comparison(Integer mutualPercent, Direction yours, Direction theirs) {}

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
