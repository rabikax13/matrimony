package com.rabi.matrimony.dto.request;

import com.rabi.matrimony.constants.PlaceOfSupply;
import jakarta.validation.constraints.NotNull;

public record PurchaseRequest(@NotNull PlaceOfSupply placeOfSupply) {}
