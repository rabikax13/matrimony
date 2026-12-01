package com.rabi.matrimony;

import java.util.List;
import java.util.Map;

public record ApiError(String code, String message, Map<String, List<String>> fieldErrors) {
}
