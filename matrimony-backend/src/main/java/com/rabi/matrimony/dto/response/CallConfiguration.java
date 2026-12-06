package com.rabi.matrimony.dto.response;

import java.util.List;

public record CallConfiguration(List<IceServer> iceServers, String iceTransportPolicy) {}
