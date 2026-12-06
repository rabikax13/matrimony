package com.rabi.matrimony.dto.response;

import com.rabi.matrimony.constants.CallAction;
import com.rabi.matrimony.constants.CallMedia;
import com.rabi.matrimony.dto.request.IceCandidate;
import java.util.UUID;

public record CallSignalResponse(String type, CallAction action, UUID callId, CallMedia media, String sdp, IceCandidate candidate, String message) {
    public static CallSignalResponse end(UUID id, String message) {
        return new CallSignalResponse("call", CallAction.END, id, null, null, null, message);
    }
}
