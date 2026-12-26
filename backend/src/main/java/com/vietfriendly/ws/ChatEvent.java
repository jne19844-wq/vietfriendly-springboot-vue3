package com.vietfriendly.ws;

import java.util.Map;

public record ChatEvent(Long userId, Map<String, Object> payload) {}
