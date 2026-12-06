package com.rabi.matrimony.controller;

import com.rabi.matrimony.constants.PhotoVariant;

import com.rabi.matrimony.dto.response.PhotoPreview;

import com.rabi.matrimony.dto.response.PhotoResponse;
import com.rabi.matrimony.service.PhotoDelivery;
import com.rabi.matrimony.service.PhotoUploadService;
import com.rabi.matrimony.service.PhotoVariants;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.UUID;

@RestController
public class PhotoController {

    public static final String PATH = "/api/photos";

    private final PhotoUploadService photos;

    private final PhotoDelivery delivery;

    PhotoController(PhotoUploadService photos, PhotoDelivery delivery) {
        this.photos = photos;
        this.delivery = delivery;
    }

    @GetMapping(PATH)
    ResponseEntity<List<PhotoPreview>> list() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(delivery.memberPhotos());
    }

    @GetMapping(PhotoDelivery.CONTENT_PATH + "/{id}")
    ResponseEntity<byte[]> image(@PathVariable UUID id,
                                 @RequestParam PhotoVariant variant, @RequestParam long expires,
                                 @RequestParam String signature) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.IMAGE_JPEG)
                .body(delivery.readCurrent(id, variant, expires, signature));
    }

    @PostMapping(path = PATH, consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    PhotoResponse upload(@RequestPart("file") MultipartFile file) {
        return photos.upload(file);
    }
}
