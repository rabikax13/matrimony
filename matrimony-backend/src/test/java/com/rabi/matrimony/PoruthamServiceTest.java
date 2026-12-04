package com.rabi.matrimony;

import org.junit.jupiter.api.Test;

import static com.rabi.matrimony.PoruthamService.Grade.*;
import static com.rabi.matrimony.PoruthamService.Status.*;
import static com.rabi.matrimony.ProfileRequest.Gender.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

class PoruthamServiceTest {
    private final PoruthamService service = new PoruthamService();

    @Test
    void bothViewersSeeTheSameTenChecksAndMissingDetailsStayPrivate() {
        var bride = new MatchingService.Settings(1, 1, false);
        var groom = new MatchingService.Settings(3, 2, false);
        var result = service.compare(FEMALE, bride, MALE, groom);
        assertEquals(READY, result.status());
        assertEquals(10, result.checks().size());
        assertEquals(3, result.agrees());
        assertEquals(result, service.compare(MALE, groom, FEMALE, bride));
        assertEquals(DETAILS_REQUIRED, service.compare(FEMALE, bride, MALE,
                new MatchingService.Settings(null, null, false)).status());
        assertEquals(TRADITIONAL_PAIR_REQUIRED, service.compare(MALE, bride, MALE, groom).status());
    }

    @Test
    void handlesMoonSignBoundariesAndKnownVedhaPair() {
        var bride = new MatchingService.Settings(1, 1, false);
        var sameSign = service.compare(FEMALE, bride, MALE, new MatchingService.Settings(3, 1, false));
        var nextSign = service.compare(FEMALE, bride, MALE, new MatchingService.Settings(3, 2, false));
        assertEquals(AGREES, grade(sameSign, "Rasi"));
        assertEquals(REVIEW, grade(nextSign, "Rasi"));
        var vedha = service.compare(FEMALE, bride, MALE, new MatchingService.Settings(18, 1, false));
        assertEquals(REVIEW, grade(vedha, "Vedha"));
        assertEquals(REVIEW, grade(vedha, "Rajju"));
    }

    private PoruthamService.Grade grade(PoruthamService.Result result, String name) {
        return result.checks().stream().filter(check -> check.name().equals(name)).findFirst().orElseThrow().grade();
    }
}
