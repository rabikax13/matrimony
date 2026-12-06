package com.rabi.matrimony.dto.request;

import com.rabi.matrimony.constants.CallAction;
import com.rabi.matrimony.constants.CallMedia;
import java.util.UUID;

public record CallSignalRequest(String type, CallAction action, UUID callId, CallMedia media, String sdp, IceCandidate candidate) {}
