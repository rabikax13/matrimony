package com.rabi.matrimony.security;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ContactNumberFilterTest {

    private final ContactNumberFilter filter = new ContactNumberFilter();

    @ParameterizedTest
    @ValueSource(strings = {
            "9876543210",
            "98765 43210",
            "9 8 7 6 5 4 3 2 1 0",
            "+91 98765-43210",
            "(987) 654.3210",
            "98/76/54/32/10",
            "98765\t43210",
            "98765\n43210",
            "98765\u00A043210",
            "98765\u200B43210",
            "９８７６５４３２１０",
            "௯௮௭௬௫௪௩௨௧௦",
            "௯௮௭௬௫ 43210",
            "٩٨٧٦٥٤٣٢١٠",
            "nine eight seven six five four three two one zero",
            "NINE-EIGHT-seven.SIX-five four three two one ZERO",
            "98765 four three two one zero",
            "ஒன்பது எட்டு ஏழு ஆறு ஐந்து நான்கு மூன்று இரண்டு ஒன்று பூஜ்ஜியம்",
            "ஒன்பது எட்டு seven six ஐந்து நான்கு 3 இரண்டு one சுழியம்",
            "ஆறு-ஏழு-எட்டு-ஒன்பது-ஐந்து-நான்கு-மூன்று-இரண்டு-ஒன்று-பூச்சியம்",
            "Email me at demo.user+test@example.com",
            "DEMO @ EXAMPLE . COM",
            "demo [at] example [dot] com",
            "demo (at) example (dot) com",
            "demo＠example．com",
            "demo\u200b@example.com",
            "@demo_person",
            "Follow me on @தமிழ்",
            "https://example.test/path",
            "www.example.test",
            "Visit example.in",
            "Find me at t.me/example",
    })
    void blocksContactDetails(String text) {
        assertTrue(filter.containsContact(text));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            "I enjoy gardening and cooking.",
            "I have two sisters and one brother.",
            "எனக்கு இரண்டு சகோதரிகள் உள்ளனர்.",
            "I graduated in 2020 and started a new role in 2021.",
            "I am 168 cm tall and have 2 pets.",
            "I live in Chennai.",
            "My favorite digits are 12345.",
            "one two three four five"
    })
    void allowsOrdinaryProfileText(String text) {
        assertFalse(filter.containsContact(text));
    }
}
