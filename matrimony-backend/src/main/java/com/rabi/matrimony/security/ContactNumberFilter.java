package com.rabi.matrimony.security;

import org.springframework.stereotype.Component;

import java.text.Normalizer;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import static java.util.Map.entry;

@Component
public class ContactNumberFilter {

    private static final Map<String, String> DIGIT_WORDS = Map.ofEntries(
            entry("zero", "0"), entry("one", "1"), entry("two", "2"), entry("three", "3"),
            entry("four", "4"), entry("five", "5"), entry("six", "6"), entry("seven", "7"),
            entry("eight", "8"), entry("nine", "9"),
            entry("பூஜ்ஜியம்", "0"), entry("பூச்சியம்", "0"), entry("சுழியம்", "0"),
            entry("ஒன்று", "1"), entry("இரண்டு", "2"), entry("மூன்று", "3"),
            entry("நான்கு", "4"), entry("ஐந்து", "5"), entry("ஆறு", "6"),
            entry("ஏழு", "7"), entry("எட்டு", "8"), entry("ஒன்பது", "9"));

    private static final Pattern FORMATTING = Pattern.compile("\\p{Cf}");
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{M}]+");
    private static final Pattern PHONE = Pattern.compile("[0-9](?:[\\p{Z}\\s\\p{P}\\p{S}]*[0-9]){9}");
    private static final Pattern CONTACT = Pattern.compile(
            "[\\p{L}\\p{N}._%+\\-]+\\s*(?:@|\\[\\s*at\\s*]|\\(\\s*at\\s*\\))\\s*"
                    + "[\\p{L}\\p{N}\\-]+(?:\\s*(?:\\.|\\[\\s*dot\\s*]|\\(\\s*dot\\s*\\))\\s*"
                    + "[\\p{L}\\p{N}\\-]+)+"
                    + "|https?\\s*:\\s*//|www\\s*\\."
                    + "|\\b[\\p{L}\\p{N}\\-]+\\.(?:com|org|net|edu|gov|io|me|in|co|info|link|app|dev)\\b"
                    + "|(?<![\\p{L}\\p{N}])@[\\p{L}\\p{N}_][\\p{L}\\p{N}_.]*");

    public boolean containsContact(String value) {
        if (value == null || value.isBlank()) {
            return false;
        }

        String normalized = Normalizer.normalize(value, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        normalized = FORMATTING.matcher(normalized).replaceAll("");
        if (CONTACT.matcher(normalized).find()) {
            return true;
        }

        String digitWordsExpanded = WORD.matcher(normalized)
                .replaceAll(word -> DIGIT_WORDS.getOrDefault(word.group(), word.group()));
        var digits = new StringBuilder(digitWordsExpanded.length());
        digitWordsExpanded.codePoints().forEach(point -> {
            int digit = Character.digit(point, 10);
            if (digit >= 0) {
                digits.append(digit);
            } else {
                digits.appendCodePoint(point);
            }
        });
        return PHONE.matcher(digits).find();
    }
}
