package com.rabi.matrimony.constants;

public enum PhotoVariant {
    BLURRED, WATERMARKED;

    public String key(String original) {
        return original + (this == BLURRED ? ".blurred.jpg" : ".watermarked.jpg");
    }
}
