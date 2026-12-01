package com.itismob.s01.group01.tripfit;

import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads AndroidManifest.xml as text; Gradle runs unit tests with the module (app/) as working directory. */
public class ManifestTest {

    private static String applicationTag() throws IOException {
        File file = new File("src/main/AndroidManifest.xml");
        if (!file.exists()) file = new File("app/src/main/AndroidManifest.xml");
        String xml = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8)
                .replaceAll("(?s)<!--.*?-->", "");
        Matcher m = Pattern.compile("(?s)<application\\b[^>]*>").matcher(xml);
        assertTrue("missing <application>", m.find());
        return m.group();
    }

    @Test
    public void manifest_declaresCleartextFalse() throws IOException {
        assertTrue(Pattern.compile("android:usesCleartextTraffic\\s*=\\s*\"false\"")
                .matcher(applicationTag()).find());
    }
}
