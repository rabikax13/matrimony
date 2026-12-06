package com.rabi.matrimony.mapper;

import com.rabi.matrimony.dto.response.PhotoResponse;
import com.rabi.matrimony.entity.PhotoEntity;

public final class PhotoMapper {
    private PhotoMapper() {}

    public static PhotoResponse response(PhotoEntity photo) {
        return new PhotoResponse(photo.id(), photo.contentType(), photo.approvalStatus().name(), photo.uploadedAt());
    }
}
