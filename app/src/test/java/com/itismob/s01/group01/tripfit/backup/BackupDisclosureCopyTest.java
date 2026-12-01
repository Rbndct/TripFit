package com.itismob.s01.group01.tripfit.backup;

import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.Test;

/**
 * The disclosure dialog is the user's consent text, so it must name everything the serialized
 * snapshot carries. {@code TripSnapshotMapperTest#serializedKeySetIsPinned_newFieldFailsTheBuild}
 * pins that key set; when it fails because a field was added, update the disclosure copy too.
 */
public class BackupDisclosureCopyTest {

    private static String disclosure() throws IOException {
        File file = new File("src/main/res/values/strings_prototype.xml");
        if (!file.exists()) file = new File("app/src/main/res/values/strings_prototype.xml");
        String xml = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        Matcher m = Pattern.compile("(?s)<string name=\"backup_disclosure_message\">(.*?)</string>")
                .matcher(xml);
        assertTrue("backup_disclosure_message is missing", m.find());
        return m.group(1).toLowerCase();
    }

    @Test
    public void disclosureNamesEverythingTheSnapshotCarries() throws IOException {
        String text = disclosure();
        String[] required = {"trip names", "destination", "dates", "stops", "times", "notes",
                "journal text", "expenses", "budget", "votes", "weather", "group member names",
                "whether a trip is archived"};
        for (String item : required) {
            assertTrue("the disclosure must mention: " + item, text.contains(item));
        }
    }

    @Test
    public void disclosureSaysPhotosAreNotSentButALinkIs() throws IOException {
        String text = disclosure();
        assertTrue(text.contains("photo"));
        assertTrue(text.contains("link"));
        assertTrue(text.contains("not the photo"));
    }

    @Test
    public void disclosureSaysOffDoesNotDeleteTheBackup() throws IOException {
        String text = disclosure();
        assertTrue(text.contains("does not delete"));
        assertTrue(text.contains("your account"));
    }
}
