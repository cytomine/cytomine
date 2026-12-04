package org.cytomine.e2etests.utils;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum TestImage {
    BMP("images/snail.bmp", "bmp"),
    PLANAR_TIFF("/fixtures/CMU-1.tiff", "tiff"),
    SVS("images/CMU-1-Small-Region.svs", "svs");

    private final String resourcePath;
    private final String extension;
}
