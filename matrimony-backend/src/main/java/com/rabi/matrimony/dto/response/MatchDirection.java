package com.rabi.matrimony.dto.response;

import java.util.List;

public record MatchDirection(int percent, int matched, List<MatchCriterion> criteria) {}
