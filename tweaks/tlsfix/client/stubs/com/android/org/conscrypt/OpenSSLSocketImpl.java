package com.android.org.conscrypt;

import java.io.IOException;

/** For the compiler only; the phone has the real one. */
public abstract class OpenSSLSocketImpl extends javax.net.ssl.SSLSocket {
    protected OpenSSLSocketImpl(SSLParametersImpl parameters) throws IOException {
    }
}
