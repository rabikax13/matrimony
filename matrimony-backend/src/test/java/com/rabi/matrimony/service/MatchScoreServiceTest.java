package com.rabi.matrimony.service;

import com.rabi.matrimony.dto.response.MatchCriterion;
import com.rabi.matrimony.constants.Gender;

import com.rabi.matrimony.dto.response.PartnerPreferencesResponse;
import com.rabi.matrimony.dto.request.ProfileRequest;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static com.rabi.matrimony.constants.Gender.FEMALE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class MatchScoreServiceTest {

    private static final MatchScoreService.Candidate CANDIDATE = new MatchScoreService.Candidate(
            FEMALE, 30, 170, "Chennai", "Bachelor's", "Never married");

    private final MatchScoreService scores = new MatchScoreService();

    @Test
    void countsTextMatchesIgnoringCaseAndSurroundingSpace() {
        var preferences = new PartnerPreferencesResponse(FEMALE, 30, 30, 170, 170,
                " chENNAI ", " BACHELOR'S ", " never MARRIED ");
        assertEquals(100, scores.score(preferences, CANDIDATE));
    }

    @ParameterizedTest
    @CsvSource(textBlock = """
            MALE,   30, 170, Chennai, Bachelor's, Never married
            FEMALE, 24, 170, Chennai, Bachelor's, Never married
            FEMALE, 30, 171, Chennai, Bachelor's, Never married
            FEMALE, 30, 170, Madurai, Bachelor's, Never married
            FEMALE, 30, 170, Chennai, Master's,   Never married
            FEMALE, 30, 170, Chennai, Bachelor's, Divorced
            """)
    void weightsEachConfiguredCriterionEqually(Gender gender, int age, int height,
                                               String city, String education, String maritalStatus) {
        var preferences = new PartnerPreferencesResponse(FEMALE, 25, 35, 160, 170,
                "Chennai", "Bachelor's", "Never married");
        var candidate = new MatchScoreService.Candidate(gender, age, height, city, education, maritalStatus);
        assertEquals(83, scores.score(preferences, candidate));
    }

    @Test
    void countsEachRangeOnceAndRoundsToTheNearestWholePercent() {
        var preferences = new PartnerPreferencesResponse(null, 25, 35, 160, 180, "Madurai", null, " \t ");
        assertEquals(67, scores.score(preferences, CANDIDATE));
    }

    @ParameterizedTest
    @CsvSource(textBlock = """
            30,   , 170,   , 100
              , 30,    , 170, 100
            31,   , 170,   ,  50
              , 30,    , 169,  50
            31,   ,    , 169,   0
            """)
    void supportsSingleSidedBounds(Integer minAge, Integer maxAge, Integer minHeight, Integer maxHeight,
                                   int expected) {
        var preferences = new PartnerPreferencesResponse(null, minAge, maxAge, minHeight, maxHeight, null, null, null);
        assertEquals(expected, scores.score(preferences, CANDIDATE));
    }

    @Test
    void explainsDirectionsAndAveragesTheUnroundedFractions() {
        var first = new PartnerPreferencesResponse(null, 25, 35, null, null, "Madurai", "Bachelor's", null);
        var second = new PartnerPreferencesResponse(null, null, null, null, null, "Chennai", null, null);
        var result = scores.compare(first, CANDIDATE, second, CANDIDATE);
        assertEquals(83, result.mutualPercent());
        assertEquals(67, result.yours().percent());
        assertEquals(100, result.theirs().percent());
        assertEquals(new MatchCriterion("City", false), result.yours().criteria().get(1));
        assertEquals(result.mutualPercent(), scores.compare(second, CANDIDATE, first, CANDIDATE).mutualPercent());
        assertNull(scores.compare(first, CANDIDATE, null, CANDIDATE).mutualPercent());
    }

    @Test
    void returnsNoScoreWhenNoCriteriaAreConfigured() {
        assertNull(scores.score(null, CANDIDATE));
        var blank = new PartnerPreferencesResponse(null, null, null, null, null, "  ", "", null);
        assertNull(scores.score(blank, CANDIDATE));
    }
}
