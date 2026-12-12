package com.hiran.apkbuilder;

import java.io.IOException;
import java.io.InputStream;

/** Public access to the stream reader used by the UI. */
public class ApkBuilderBridge {
    public static byte[] readAll(InputStream in) throws IOException {
        return ApkBuilder.readAll(in);
    }
}
