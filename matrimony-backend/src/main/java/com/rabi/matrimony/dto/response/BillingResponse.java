package com.rabi.matrimony.dto.response;

import com.rabi.matrimony.constants.PaymentMode;
import java.time.OffsetDateTime;
import java.util.List;

public record BillingResponse(PaymentMode mode, boolean checkoutAvailable, boolean plusActive, OffsetDateTime plusUntil,
                 int subtotalPaise, int taxPaise, int planDays, List<OrderResponse> orders) {}
