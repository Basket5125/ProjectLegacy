package net.ple.tweaks.ytgdata;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import net.ple.tweaks.ytgdata.proto.ProtoReader;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class SearchPagesTest {
    private static final int SECTION = 50195462;
    private static final int SECTION_LIST = 49399797;

    @AfterEach
    void forgetVersion() {
        YoutubeiResponses.setClientVersion(6, "");
    }

    @Test
    void nextPageOfVersion5GoesIntoTheSameCard() throws Exception {
        YoutubeiResponses.setClientVersion(5, "5.18.5");
        assertEquals(SECTION, pageKind());
    }

    @Test
    void nextPageOfLaterVersionsIsASectionList() throws Exception {
        YoutubeiResponses.setClientVersion(12, "12.01.55");
        assertEquals(SECTION_LIST, pageKind());
    }

    /** The one field inside continuationContents (7), which must be all the answer holds. */
    private static int pageKind() throws Exception {
        List<InnertubeEndpoint.Video> none = new ArrayList<InnertubeEndpoint.Video>();
        byte[] answer = YoutubeiResponses.searchContinuation(none, 0, "token");
        ProtoReader root = new ProtoReader(answer, 0, answer.length);
        assertEquals(7, root.readTag() >>> 3);
        return root.readMessage().readTag() >>> 3;
    }
}
