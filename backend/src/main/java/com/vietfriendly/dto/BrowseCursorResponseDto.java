package com.vietfriendly.dto;

import java.util.List;

public record BrowseCursorResponseDto(
    List<MemberCardDto> content,
    String tab,
    Long starttime,
    Long nextStarttime,
    Long nextStartId,
    List<Long> prevtimes,
    int pageNumber,
    int size,
    long totalElements,
    boolean hasNext,
    boolean hasPrev
) {}
