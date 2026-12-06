package com.rabi.matrimony.utils;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

public final class ProfileHeight {

    public static final int MIN_CM = 50;
    public static final int MAX_CM = 275;
    public static final String ERROR = "Enter a height between " + MIN_CM + " and " + MAX_CM + " cm.";

    private ProfileHeight() {
    }

    public static final class WholeCentimeters extends ValueDeserializer<Integer> {

        @Override
        public Integer deserialize(JsonParser parser, DeserializationContext context) {
            if (!parser.hasToken(JsonToken.VALUE_NUMBER_INT)) {
                return context.reportInputMismatch(Integer.class, "Use a whole number in cm.");
            }
            return parser.getIntValue();
        }
    }
}
