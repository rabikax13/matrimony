package com.rabi.matrimony.dto.response;

import java.util.List;

public record MatchingDashboard(MatchingSettings settings, List<SavedProfile> shortlist, List<SavedSearch> savedSearches, List<ProfileVisit> visitors,
                 boolean shortlistExportAvailable) {}
