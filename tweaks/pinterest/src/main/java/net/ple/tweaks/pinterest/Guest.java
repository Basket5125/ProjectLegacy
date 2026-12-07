package net.ple.tweaks.pinterest;

import java.util.ArrayList;
import java.util.List;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Guest mode: the old app has no signed-out browsing (it opens on a sign-in wall), but most of the v3 API still
 * answers signed, token-less calls. Signing in as {@code guest} hands the app the token {@link #TOKEN}; requests
 * carrying it are forwarded without a token, the home feed becomes a category feed, the account's own lists are
 * empty, and edits are refused with a dialog instead of the error codes that make the app sign out.
 */
final class Guest {
    static final String TOKEN = "ple-guest";
    static final String USERNAME = "guest";

    /** v3 error codes the old app treats as "signed out" (ApiResponseHandler.noAuth): never return them to a guest. */
    static boolean isAuthFailure(int code) {
        return code == 2 || code == 3 || code == 4 || code == 81;
    }

    private Guest() {
    }

    static boolean isGuestLogin(String usernameOrEmail) {
        return usernameOrEmail != null && USERNAME.equalsIgnoreCase(usernameOrEmail.trim());
    }

    static boolean isGuest(String authorization) {
        return authorization != null && authorization.trim().equals("Bearer " + TOKEN);
    }

    static JSONObject user() {
        JSONObject u = new JSONObject();
        try {
            u.put("id", "0");
            u.put("type", "user");
            u.put("username", USERNAME);
            u.put("first_name", "Guest");
            u.put("last_name", "");
            u.put("full_name", "Guest");
            u.put("about", "Browsing without an account (PLE guest mode)");
            u.put("gender", "unspecified");
            u.put("image_medium_url", "http://s.pinimg.com/images/user/default_140.png");
            u.put("image_large_url", "http://s.pinimg.com/images/user/default_280.png");
            u.put("pin_count", 0);
            u.put("board_count", 0);
            u.put("like_count", 0);
            u.put("follower_count", 0);
            u.put("following_count", 0);
            u.put("secret_board_count", 0);
            u.put("email_verified", true);
            u.put("has_password", true);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        return u;
    }

    static String loginResponse() {
        JSONObject data = new JSONObject();
        try {
            data.put("access_token", TOKEN);
            data.put("user", user());
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        return ApiJson.success(data);
    }

    /**
     * Drops query parameters that make a call need an account: guided search's {@code term_meta[]} and
     * {@code add_refine[]} (the chips under the search box) turn {@code search/pins/} into "Missing access token";
     * the plain query still works.
     */
    static List<String[]> filterQuery(List<String[]> query) {
        List<String[]> out = new ArrayList<String[]>();
        for (String[] p : query) {
            if (!p[0].startsWith("term_meta") && !p[0].startsWith("add_refine")) {
                out.add(p);
            }
        }
        return out;
    }

    /** Path (after {@code /v3/}) the guest's GET is sent to instead, or null to forward it unchanged. */
    static String mapGet(String path, String guestFeed) {
        if (path.equals("feeds/home/")) {
            String feed = guestFeed == null ? "" : guestFeed.trim();
            if (!feed.matches("[A-Za-z0-9_-]{1,64}")) {
                feed = "home_decor";
            }
            return "feeds/" + feed + "/";
        }
        return null;
    }

    /** A synthetic answer for a guest GET that has no token-less equivalent, or null to forward it. */
    static String answerGet(String path) {
        if (path.equals("users/me/") || path.equals("users/0/")) {
            return ApiJson.success(user());
        }
        if (path.startsWith("users/me/") || path.startsWith("users/0/") || path.startsWith("notifications/")
                || path.startsWith("conversations/") || path.startsWith("search/me/")
                || path.startsWith("search/user_pins/me/") || path.startsWith("users/contacts/")
                || path.startsWith("users/boards/collaborator_invites/") || path.equals("address_book/")) {
            if (path.equals("notifications/unseen/counts/")) {
                return ApiJson.success(new JSONObject());
            }
            return ApiJson.emptyList();
        }
        if (path.equals("users/settings/")) {
            return ApiJson.success(user());
        }
        return null;
    }

    /**
     * True for calls the user makes on purpose (pin, like, comment, follow, edit): a guest gets a dialog. Every other
     * non-GET call (analytics, experiments, device registration, logout) is answered with plain success.
     */
    static boolean isUserAction(String method, String path) {
        if (path.startsWith("callback/") || path.startsWith("log/") || path.startsWith("experiments/")
                || path.startsWith("experiences/") || path.startsWith("register/track_action/")
                || path.startsWith("users/devices/") || path.startsWith("orientation/")
                || path.startsWith("gatekeeper/") || path.equals("logout/") || path.startsWith("search/recent/")
                || path.equals("batch/") || path.endsWith("/mark/") || path.startsWith("offsite/")) {
            return false;
        }
        return !"GET".equals(method);
    }

    static String actionRefused() {
        return ApiJson.failure(8, "Guest mode",
                "Sign in with a Pinterest account to save, like, comment or follow. (PLE guest mode is read-only.)");
    }
}
