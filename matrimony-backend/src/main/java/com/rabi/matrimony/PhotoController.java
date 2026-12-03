package com.rabi.matrimony;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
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
class PhotoController {

    static final String PATH = "/api/photos";

    private final PhotoUploadService photos;

    private final PhotoDelivery delivery;

    PhotoController(PhotoUploadService photos, PhotoDelivery delivery) {
        this.photos = photos;
        this.delivery = delivery;
    }

    @GetMapping(PATH)
    ResponseEntity<List<PhotoDelivery.Preview>> list(Authentication authentication) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(delivery.memberPhotos(UUID.fromString(authentication.getName())));
    }

    @GetMapping(PhotoDelivery.CONTENT_PATH + "/{id}")
    ResponseEntity<byte[]> image(Authentication authentication, @PathVariable UUID id,
                                 @RequestParam PhotoVariants.Variant variant, @RequestParam long expires,
                                 @RequestParam String signature) {
        boolean admin = authentication.getAuthorities().stream()
                .anyMatch(authority -> authority.getAuthority().equals("ROLE_ADMIN"));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.IMAGE_JPEG)
                .body(delivery.read(UUID.fromString(authentication.getName()), admin, id, variant, expires, signature));
    }

    @PostMapping(path = PATH, consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    PhotoResponse upload(Authentication authentication, @RequestPart("file") MultipartFile file) {
        return photos.upload(UUID.fromString(authentication.getName()), file);
    }
}
