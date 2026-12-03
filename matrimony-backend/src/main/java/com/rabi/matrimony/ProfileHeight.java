package com.rabi.matrimony;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

final class ProfileHeight {

    static final int MIN_CM = 50;
    static final int MAX_CM = 275;
    static final String ERROR = "Enter a height between " + MIN_CM + " and " + MAX_CM + " cm.";

    private ProfileHeight() {
    }

    static final class WholeCentimeters extends ValueDeserializer<Integer> {

        @Override
        public Integer deserialize(JsonParser parser, DeserializationContext context) {
            if (!parser.hasToken(JsonToken.VALUE_NUMBER_INT)) {
                return context.reportInputMismatch(Integer.class, "Use a whole number in cm.");
            }
            return parser.getIntValue();
        }
    }
}
