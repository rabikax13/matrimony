package com.rabi.matrimony.service;

import com.rabi.matrimony.constants.PoruthamGrade;
import com.rabi.matrimony.dto.response.PoruthamResult;
import com.rabi.matrimony.dto.response.MatchingSettings;
import org.junit.jupiter.api.Test;

import static com.rabi.matrimony.constants.Gender.*;
import static com.rabi.matrimony.constants.PoruthamGrade.*;
import static com.rabi.matrimony.constants.PoruthamStatus.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

class PoruthamServiceTest {
    private final PoruthamService service = new PoruthamService();

    @Test
    void bothViewersSeeTheSameTenChecksAndMissingDetailsStayPrivate() {
        var bride = new MatchingSettings(1, 1, false);
        var groom = new MatchingSettings(3, 2, false);
        var result = service.compare(FEMALE, bride, MALE, groom);
        assertEquals(READY, result.status());
        assertEquals(10, result.checks().size());
        assertEquals(3, result.agrees());
        assertEquals(result, service.compare(MALE, groom, FEMALE, bride));
        assertEquals(DETAILS_REQUIRED, service.compare(FEMALE, bride, MALE,
                new MatchingSettings(null, null, false)).status());
        assertEquals(TRADITIONAL_PAIR_REQUIRED, service.compare(MALE, bride, MALE, groom).status());
    }

    @Test
    void handlesMoonSignBoundariesAndKnownVedhaPair() {
        var bride = new MatchingSettings(1, 1, false);
        var sameSign = service.compare(FEMALE, bride, MALE, new MatchingSettings(3, 1, false));
        var nextSign = service.compare(FEMALE, bride, MALE, new MatchingSettings(3, 2, false));
        assertEquals(AGREES, grade(sameSign, "Rasi"));
        assertEquals(REVIEW, grade(nextSign, "Rasi"));
        var vedha = service.compare(FEMALE, bride, MALE, new MatchingSettings(18, 1, false));
        assertEquals(REVIEW, grade(vedha, "Vedha"));
        assertEquals(REVIEW, grade(vedha, "Rajju"));
    }

    private PoruthamGrade grade(PoruthamResult result, String name) {
        return result.checks().stream().filter(check -> check.name().equals(name)).findFirst().orElseThrow().grade();
    }
}
