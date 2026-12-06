package com.rabi.matrimony.service;

import com.rabi.matrimony.exception.PhotoUploadException;
import com.rabi.matrimony.integration.PhotoObjectStorage;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.context.WebApplicationContext;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;

@SpringBootTest
class PhotoUploadIntegrationTest {

    private static final String PATH = "/api/photos";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private JdbcClient jdbc;

    @MockitoBean
    private PhotoObjectStorage storage;

    private MockMvc mvc;
    private UUID accountId;
    private UUID profileId;

    @BeforeEach
    void setUp() {
        mvc = webAppContextSetup(context).apply(springSecurity()).build();
        accountId = UUID.randomUUID();
        profileId = UUID.randomUUID();
        jdbc.sql("INSERT INTO accounts (id, role, status) VALUES (:id, 'MEMBER', 'ACTIVE')")
                .param("id", accountId).update();
        jdbc.sql("""
                INSERT INTO profiles (id, account_id, full_name, gender, date_of_birth, marital_status,
                    height_cm, city, education, occupation)
                VALUES (:id, :accountId, 'Photo Test', 'FEMALE', '1990-01-01', 'Single',
                    166, 'Chennai', 'College', 'Engineer')
                """).param("id", profileId).param("accountId", accountId).update();
    }

    @AfterEach
    void cleanUp() {
        jdbc.sql("DELETE FROM accounts WHERE id = :id").param("id", accountId).update();
    }

    @Test
    void storesOnlyReencodedPixelsAndReturnsNoStorageKey() throws Exception {
        byte[] original = jpegWithGpsExif();
        mvc.perform(multipart(PATH).file(new MockMultipartFile("file", "photo.png", "image/png", original))
                        .with(user(accountId.toString()).roles("MEMBER")).with(csrf()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.contentType").value("image/jpeg"))
                .andExpect(jsonPath("$.approvalStatus").value("PENDING"))
                .andExpect(jsonPath("$.storageKey").doesNotExist())
                .andExpect(jsonPath("$.url").doesNotExist());

        var photo = ArgumentCaptor.forClass(PhotoSanitizer.CleanPhoto.class);
        String key = jdbc.sql("SELECT storage_key FROM photos WHERE profile_id = :id")
                .param("id", profileId).query(String.class).single();
        assertTrue(key.startsWith("profiles/" + profileId + "/"));
        verify(storage).put(eq(key), photo.capture());
        verify(storage).put(eq(key + ".blurred.jpg"), any());
        verify(storage).put(eq(key + ".watermarked.jpg"), any());
        assertTrue(new String(original, StandardCharsets.ISO_8859_1).contains("Exif"));
        assertFalse(new String(photo.getValue().content(), StandardCharsets.ISO_8859_1).contains("Exif"));
        var decoded = ImageIO.read(new ByteArrayInputStream(photo.getValue().content()));
        assertEquals(3, decoded.getWidth());
        assertEquals(2, decoded.getHeight());
    }

    @Test
    void acceptsPngAndKeepsItsTransparency() throws Exception {
        var input = new BufferedImage(2, 2, BufferedImage.TYPE_INT_ARGB);
        input.setRGB(0, 0, 0xFF123456);
        var encoded = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(input, "png", encoded));

        mvc.perform(multipart(PATH).file(new MockMultipartFile("file", encoded.toByteArray()))
                        .with(user(accountId.toString()).roles("MEMBER")).with(csrf()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.contentType").value("image/png"));

        var stored = ArgumentCaptor.forClass(PhotoSanitizer.CleanPhoto.class);
        verify(storage).put(argThat(key -> key.endsWith(".png")), stored.capture());
        var decoded = ImageIO.read(new ByteArrayInputStream(stored.getValue().content()));
        assertEquals(0xFF123456, decoded.getRGB(0, 0));
        assertEquals(0, decoded.getRGB(0, 1));
    }

    @Test
    void rejectsAnInvisiblePngBeforeWritingToStorage() throws Exception {
        var encoded = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_ARGB), "png", encoded));
        mvc.perform(multipart(PATH).file(new MockMultipartFile("file", encoded.toByteArray()))
                        .with(user(accountId.toString()).roles("MEMBER")).with(csrf()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PHOTO_TRANSPARENT"));
        verifyNoInteractions(storage);
    }

    @Test
    void rejectsUnauthenticatedOversizedAndUnsupportedUploads() throws Exception {
        var fake = new MockMultipartFile("file", "photo.png", "image/png", "<svg/>".getBytes(StandardCharsets.UTF_8));
        mvc.perform(multipart(PATH).file(fake).with(csrf())).andExpect(status().isUnauthorized());
        mvc.perform(multipart(PATH).file(fake).with(user(accountId.toString()).roles("MEMBER")))
                .andExpect(status().isForbidden());
        mvc.perform(multipart(PATH).file(fake).with(user(accountId.toString()).roles("MEMBER")).with(csrf()))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.fieldErrors.file[0]").exists());
        mvc.perform(multipart(PATH).file(new MockMultipartFile("file", new byte[5 * 1024 * 1024 + 1]))
                        .with(user(accountId.toString()).roles("MEMBER")).with(csrf()))
                .andExpect(status().isPayloadTooLarge());
        mvc.perform(multipart(PATH).file(new MockMultipartFile("file", jpegWithGpsExif()))
                        .with(user(UUID.randomUUID().toString()).roles("MEMBER")).with(csrf()))
                .andExpect(status().isNotFound());
        verifyNoInteractions(storage);
    }

    @Test
    void rollsBackThePhotoRowWhenStorageFails() throws Exception {
        doThrow(PhotoUploadException.storageUnavailable()).when(storage).put(anyString(), any());
        mvc.perform(multipart(PATH).file(new MockMultipartFile("file", jpegWithGpsExif()))
                        .with(user(accountId.toString()).roles("MEMBER")).with(csrf()))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("PHOTO_STORAGE_UNAVAILABLE"));
        assertEquals(0L, jdbc.sql("SELECT count(*) FROM photos WHERE profile_id = :id")
                .param("id", profileId).query(Long.class).single());
        var key = ArgumentCaptor.forClass(String.class);
        verify(storage).put(key.capture(), any());
        verify(storage).delete(key.getValue());
    }

    private byte[] jpegWithGpsExif() throws Exception {
        var jpeg = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(new BufferedImage(3, 2, BufferedImage.TYPE_INT_RGB), "jpeg", jpeg));
        byte[] original = jpeg.toByteArray();
        byte[] gpsExif = HexFormat.of().parseHex(
                "45786966000049492a0008000000010025880400010000001a00000000000000"
                        + "020001000200020000004e00000002000500030000003800000000000000"
                        + "0d0000000100000000000000010000000000000001000000");
        var tagged = new ByteArrayOutputStream();
        tagged.write(original, 0, 2);
        tagged.writeBytes(new byte[] {(byte) 0xff, (byte) 0xe1, 0, (byte) (gpsExif.length + 2)});
        tagged.writeBytes(gpsExif);
        tagged.write(original, 2, original.length - 2);
        return tagged.toByteArray();
    }
}
