package com.rabi.matrimony.service;

import com.rabi.matrimony.dto.response.MatchingSettings;
import com.rabi.matrimony.constants.PoruthamStatus;
import com.rabi.matrimony.constants.PoruthamGrade;
import com.rabi.matrimony.dto.response.PoruthamResult;
import com.rabi.matrimony.dto.response.PoruthamCheck;
import com.rabi.matrimony.constants.Gender;

import com.rabi.matrimony.dto.request.ProfileRequest;

import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Set;

import static com.rabi.matrimony.constants.Gender.FEMALE;
import static com.rabi.matrimony.constants.PoruthamGrade.*;


@Service
public class PoruthamService {
    private static final Set<Integer> DEVA = Set.of(1, 5, 7, 8, 13, 15, 17, 22, 27);
    private static final Set<Integer> MANUSHYA = Set.of(2, 4, 6, 11, 12, 20, 21, 25, 26);
    private static final List<String> YONI = List.of("Horse", "Elephant", "Sheep", "Serpent", "Serpent", "Dog",
            "Cat", "Sheep", "Cat", "Rat", "Rat", "Cow", "Buffalo", "Tiger", "Buffalo", "Tiger", "Deer",
            "Deer", "Dog", "Monkey", "Mongoose", "Monkey", "Lion", "Horse", "Lion", "Cow", "Elephant");
    private static final Set<Set<String>> HOSTILE_YONI = Set.of(Set.of("Horse", "Buffalo"), Set.of("Elephant", "Lion"),
            Set.of("Sheep", "Monkey"), Set.of("Serpent", "Mongoose"), Set.of("Dog", "Deer"), Set.of("Cat", "Rat"),
            Set.of("Cow", "Tiger"));
    private static final List<String> RASI = List.of("Mesham", "Rishabam", "Mithunam", "Kadakam", "Simmam",
            "Kanni", "Thulam", "Virutchigam", "Thanusu", "Makaram", "Kumbam", "Meenam");
    private static final List<String> LORDS = List.of("Mars", "Venus", "Mercury", "Moon", "Sun", "Mercury",
            "Venus", "Mars", "Jupiter", "Saturn", "Saturn", "Jupiter");
    private static final List<Set<Integer>> VASYA = List.of(Set.of(4, 7), Set.of(3, 6), Set.of(5), Set.of(8, 7),
            Set.of(6), Set.of(2, 11), Set.of(9), Set.of(3, 5), Set.of(11), Set.of(10, 0), Set.of(11), Set.of(9));
    private static final List<Set<Integer>> RAJJU = List.of(Set.of(1, 9, 10, 18, 19, 27), Set.of(2, 8, 11, 17, 20, 26),
            Set.of(3, 7, 12, 16, 21, 25), Set.of(4, 6, 13, 15, 22, 24), Set.of(5, 14, 23));
    private static final List<String> RAJJU_NAMES = List.of("Foot", "Thigh", "Navel", "Neck", "Head");
    private static final List<Set<Integer>> VEDHA = List.of(Set.of(1, 18), Set.of(2, 17), Set.of(3, 16), Set.of(4, 15),
            Set.of(6, 22), Set.of(7, 21), Set.of(8, 20), Set.of(9, 19), Set.of(10, 27), Set.of(11, 26),
            Set.of(12, 25), Set.of(13, 24), Set.of(5, 14, 23));

    public PoruthamResult compare(Gender firstGender, MatchingSettings first,
                   Gender secondGender, MatchingSettings second) {
        if (firstGender == secondGender) return new PoruthamResult(PoruthamStatus.TRADITIONAL_PAIR_REQUIRED, 0, List.of());
        if (first.birthStar() == null || second.birthStar() == null) {
            return new PoruthamResult(PoruthamStatus.DETAILS_REQUIRED, 0, List.of());
        }
        var bride = firstGender == FEMALE ? first : second;
        var groom = firstGender == FEMALE ? second : first;
        int brideStar = bride.birthStar();
        int groomStar = groom.birthStar();
        int starCount = Math.floorMod(groomStar - brideStar, 27) + 1;
        int brideRasi = rasi(bride);
        int groomRasi = rasi(groom);
        int rasiCount = Math.floorMod(groomRasi - brideRasi, 12) + 1;
        String brideGana = gana(brideStar);
        String groomGana = gana(groomStar);
        String brideYoni = YONI.get(brideStar - 1);
        String groomYoni = YONI.get(groomStar - 1);
        String brideLord = LORDS.get(brideRasi);
        String groomLord = LORDS.get(groomRasi);
        String rasiPair = pair(RASI.get(brideRasi), RASI.get(groomRasi));
        String brideRajju = rajju(brideStar);
        String groomRajju = rajju(groomStar);
        boolean vedha = brideStar != groomStar && VEDHA.stream()
                .anyMatch(group -> group.contains(brideStar) && group.contains(groomStar));

        var checks = List.of(
                check("Dina", grades(Set.of(0, 2, 4, 6, 8).contains(starCount % 9)), "Birth-star count: " + starCount),
                check("Gana", brideGana.equals(groomGana) ? AGREES
                        : List.of(brideGana, groomGana).contains("Rakshasa") ? REVIEW : MODERATE, pair(brideGana, groomGana)),
                check("Mahendra", grades(Set.of(4, 7, 10, 13, 16, 19, 22, 25).contains(starCount)),
                        "Birth-star count: " + starCount),
                check("Stree Deergha", starCount > 13 ? AGREES : starCount > 9 ? MODERATE : REVIEW,
                        "Birth-star count: " + starCount),
                check("Yoni", grades(brideYoni.equals(groomYoni) || !HOSTILE_YONI.contains(Set.of(brideYoni, groomYoni))),
                        pair(brideYoni, groomYoni)),
                check("Rasi", Set.of(1, 7, 9, 10, 11).contains(rasiCount) ? AGREES : rasiCount == 12 ? MODERATE : REVIEW,
                        rasiPair + " · sign count: " + rasiCount),
                check("Rasi Adhipathi", lordGrade(brideLord, groomLord), pair(brideLord, groomLord)),
                check("Vasya", brideRasi == groomRasi || VASYA.get(brideRasi).contains(groomRasi) ? AGREES
                        : VASYA.get(groomRasi).contains(brideRasi) ? MODERATE : REVIEW, rasiPair),
                check("Rajju", grades(!brideRajju.equals(groomRajju)), pair(brideRajju, groomRajju)),
                check("Vedha", grades(!vedha), vedha ? "The stars form a Vedha pair." : "The stars do not form a Vedha pair."));
        int agrees = (int) checks.stream().filter(check -> check.grade() == AGREES).count();
        return new PoruthamResult(PoruthamStatus.READY, agrees, checks);
    }

    private static int rasi(MatchingSettings details) {
        return ((details.birthStar() - 1) * 4 + details.birthPada() - 1) / 9;
    }

    private static String gana(int star) {
        return DEVA.contains(star) ? "Deva" : MANUSHYA.contains(star) ? "Manushya" : "Rakshasa";
    }

    private static String rajju(int star) {
        for (int index = 0; index < RAJJU.size(); index++) {
            if (RAJJU.get(index).contains(star)) return RAJJU_NAMES.get(index);
        }
        throw new IllegalArgumentException("Unknown birth star");
    }

    private static PoruthamGrade lordGrade(String first, String second) {
        if (first.equals(second) || (friends(first).contains(second) && friends(second).contains(first))) return AGREES;
        return enemies(first).contains(second) && enemies(second).contains(first) ? REVIEW : MODERATE;
    }

    private static Set<String> friends(String lord) {
        return switch (lord) {
            case "Sun" -> Set.of("Moon", "Mars", "Jupiter");
            case "Moon" -> Set.of("Sun", "Mercury");
            case "Mars" -> Set.of("Sun", "Moon", "Jupiter");
            case "Mercury" -> Set.of("Sun", "Venus");
            case "Jupiter" -> Set.of("Sun", "Moon", "Mars");
            case "Venus" -> Set.of("Mercury", "Saturn");
            case "Saturn" -> Set.of("Mercury", "Venus");
            default -> throw new IllegalArgumentException("Unknown moon-sign lord");
        };
    }

    private static Set<String> enemies(String lord) {
        return switch (lord) {
            case "Sun" -> Set.of("Venus", "Saturn");
            case "Moon" -> Set.of();
            case "Mars" -> Set.of("Mercury");
            case "Mercury" -> Set.of("Moon");
            case "Jupiter" -> Set.of("Mercury", "Venus");
            case "Venus" -> Set.of("Sun", "Moon");
            case "Saturn" -> Set.of("Sun", "Moon", "Mars");
            default -> throw new IllegalArgumentException("Unknown moon-sign lord");
        };
    }

    private static String pair(String first, String second) {
        return first + " · " + second;
    }

    private static PoruthamCheck check(String name, PoruthamGrade grade, String explanation) {
        return new PoruthamCheck(name, grade, explanation);
    }

    private static PoruthamGrade grades(boolean agrees) {
        return agrees ? AGREES : REVIEW;
    }

}
