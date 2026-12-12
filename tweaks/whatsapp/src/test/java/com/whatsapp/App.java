package com.whatsapp;

import java.io.Serializable;

/** Test double with the same shape as the old app's {@code com.whatsapp.App$Me}, to check the seeded bytes. */
public final class App {

    private App() {
    }

    public static class Me implements Serializable {
        private static final long serialVersionUID = -0x1b17522e531f9a56L;
        public String cc;
        public String jabber_id;
        public String number;
    }
}
