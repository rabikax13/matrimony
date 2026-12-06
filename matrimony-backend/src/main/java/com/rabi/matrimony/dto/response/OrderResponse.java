package com.rabi.matrimony.dto.response;

import com.rabi.matrimony.constants.OrderStatus;
import com.rabi.matrimony.constants.PaymentMode;
import com.rabi.matrimony.constants.PlaceOfSupply;
import java.time.OffsetDateTime;
import java.util.UUID;

public record OrderResponse(UUID id, PaymentMode provider, OrderStatus state, PlaceOfSupply placeOfSupply, int totalPaise,
                 OffsetDateTime createdAt, OffsetDateTime paidAt, OffsetDateTime accessUntil,
                 OffsetDateTime refundedAt, String checkoutUrl, boolean checkoutExpired) {}
