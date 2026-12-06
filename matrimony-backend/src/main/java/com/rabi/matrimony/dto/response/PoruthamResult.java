package com.rabi.matrimony.dto.response;

import com.rabi.matrimony.constants.PoruthamStatus;
import java.util.List;

public record PoruthamResult(PoruthamStatus status, int agrees, List<PoruthamCheck> checks) {}
