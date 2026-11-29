package net.ple.engine.caps;

import android.os.Build;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.security.KeyStore;
import java.security.cert.X509Certificate;
import java.util.Map;
import net.ple.engine.log.EngineLogImpl;
import net.ple.engine.pki.PkiStore;
import net.ple.engine.root.RootAccess;
import net.ple.engine.state.EngineState;
import net.ple.pki.AndroidCaFormat;
import net.ple.pki.BksV1Store;
import net.ple.pki.SubjectHashOld;
import net.ple.root.SystemCaStore;

/**
 * {@code ca_trust}: the device CA trusted system-wide (prompt §6.1).
 * <ul>
 *   <li>root, API 14+: {@code /system/etc/security/cacerts/<subject_hash_old>.N} in Android's own file format;</li>
 *   <li>root, API 9–13: entry added to {@code cacerts.bks} (BKS-V1), checked with the platform's own BKS loader
 *       before the file is replaced; teardown restores the original bytes;</li>
 *   <li>no root, API 14+: NEEDS_SETUP through {@code KeyChain} (manager UI, Phase 3) — not automated here.</li>
 * </ul>
 */
public final class CaTrustCapability implements Capability {

    public static final String ID = "ca_trust";
    private static final String KEY_FILE = "ca_trust.file";
    private static final String KEY_BKS = "ca_trust.bks";

    private final RootAccess root;
    private final PkiStore pki;
    private final EngineState state;
    private final File backupDir;
    private final EngineLogImpl log;

    public CaTrustCapability(RootAccess root, PkiStore pki, EngineState state, File backupDir, EngineLogImpl log) {
        this.root = root;
        this.pki = pki;
        this.state = state;
        this.backupDir = backupDir;
        this.log = log;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public Status check() {
        if (root.detect().found) {
            return new Status(Availability.NEEDS_SETUP, "system store via root");
        }
        if (Build.VERSION.SDK_INT >= 14) {
            return new Status(Availability.NEEDS_SETUP, "user store via KeyChain (screen lock required)");
        }
        return new Status(Availability.UNSUPPORTED, "Android 2.3 without root cannot trust a new CA");
    }

    private SystemCaStore store() throws Exception {
        return new SystemCaStore(root.files(), backupDir);
    }

    @Override
    public void setup() throws Exception {
        X509Certificate ca = pki.ca().certificate();
        if (!root.detect().found) {
            throw new IllegalStateException("ca_trust without root needs the KeyChain flow of the manager UI");
        }
        SystemCaStore store = store();
        if (Build.VERSION.SDK_INT >= 14 && store.hasCertDirectory()) {
            byte[] content = AndroidCaFormat.render(ca).getBytes("UTF-8");
            String name = freeName(store, ca, content);
            if (!store.isCertFileInstalled(name, content)) {
                store.installCertFile(name, content);
            }
            state.setCapabilityData(KEY_FILE, name);
            log.info(ID, "CA " + pki.ca().fingerprintSha256() + " installed as cacerts/" + name);
            return;
        }
        byte[] original = store.readBks();
        char[] pw = BksV1Store.ANDROID_PASSWORD.toCharArray();
        BksV1Store bks = BksV1Store.load(original, pw);
        if (bks.aliasOf(ca) == null) {
            bks.addCertificate("ple-device-ca", ca, System.currentTimeMillis());
            byte[] updated = bks.store(pw);
            verifyWithPlatform(updated, ca);
            store.replaceBks(updated);
        }
        state.setCapabilityData(KEY_BKS, "1");
        log.info(ID, "CA " + pki.ca().fingerprintSha256() + " added to cacerts.bks (" + (bks.size()) + " entries)");
    }

    /** Prompt §6.1: the system must still be able to open the keystore — checked before replacing it. */
    private static void verifyWithPlatform(byte[] bks, X509Certificate ca) throws Exception {
        KeyStore ks = KeyStore.getInstance("BKS");
        ks.load(new ByteArrayInputStream(bks), BksV1Store.ANDROID_PASSWORD.toCharArray());
        if (ks.getCertificateAlias(ca) == null) {
            throw new IllegalStateException("platform BKS loader does not see the added CA");
        }
    }

    /** {@code <hash>.0}, or the next index if another certificate already uses that name. */
    private static String freeName(SystemCaStore store, X509Certificate ca, byte[] content) throws Exception {
        for (int i = 0; i < 10; i++) {
            String name = SubjectHashOld.fileName(ca, i);
            if (!store.isCertFilePresent(name) || store.isCertFileInstalled(name, content)) {
                return name;
            }
        }
        throw new IllegalStateException("no free cacerts file name for the CA");
    }

    @Override
    public void teardown() throws Exception {
        SystemCaStore store = store();
        String name = state.capabilityData(KEY_FILE);
        if (name != null) {
            store.removeCertFile(name);
            state.setCapabilityData(KEY_FILE, null);
            log.info(ID, "removed cacerts/" + name);
        }
        if (state.capabilityData(KEY_BKS) != null) {
            boolean restored = store.restoreBks();
            state.setCapabilityData(KEY_BKS, null);
            log.info(ID, "cacerts.bks restored=" + restored);
        }
    }

    @Override
    public boolean isInPlace() throws Exception {
        String name = state.capabilityData(KEY_FILE);
        if (name != null) {
            byte[] content = AndroidCaFormat.render(pki.ca().certificate()).getBytes("UTF-8");
            return store().isCertFileInstalled(name, content);
        }
        if (state.capabilityData(KEY_BKS) != null) {
            BksV1Store bks = BksV1Store.load(store().readBks(), BksV1Store.ANDROID_PASSWORD.toCharArray());
            return bks.aliasOf(pki.ca().certificate()) != null;
        }
        return false;
    }

    @Override
    public void sync(Map<String, String> hosts) {
        // host independent
    }
}
