package android.webkit;

/** For the compiler only: the constructor is hidden. */
public class HttpAuthHandler extends android.os.Handler {
    public HttpAuthHandler() {
    }

    public boolean useHttpAuthUsernamePassword() {
        return false;
    }

    public void proceed(String name, String password) {
    }

    public void cancel() {
    }
}
