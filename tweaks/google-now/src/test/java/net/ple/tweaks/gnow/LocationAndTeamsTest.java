package net.ple.tweaks.gnow;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class LocationAndTeamsTest {

    @Test
    void prefersGpsInModernDump() {
        String dump = "  Last Known Locations:\n"
                + "    network: Location[network 10.500000,20.250000 acc=30 et=+1h]\n"
                + "    gps: Location[gps 11.125000,-21.500000 acc=5 et=+1h]\n";
        assertArrayEquals(new double[] {11.125, -21.5}, PhoneLocation.parse(dump), 1e-9);
    }

    @Test
    void readsGingerbreadDump() {
        String dump = "mLastKnownLocation=Location[mProvider=network,mTime=1,mLatitude=10.5,mLongitude=20.25,mHasAltitude=false]";
        assertArrayEquals(new double[] {10.5, 20.25}, PhoneLocation.parse(dump), 1e-9);
    }

    @Test
    void noLocation() {
        assertNull(PhoneLocation.parse("  Last Known Locations:\n  Geofences:\n"));
    }

    @Test
    void simplifiesClubNames() {
        assertEquals("Bayern Munich", LocalTeams.simplify("FC Bayern Munich"));
        assertEquals("Chelsea", LocalTeams.simplify("Chelsea F.C."));
        assertEquals("Real Madrid", LocalTeams.simplify("Real Madrid Club de Fútbol"));
        assertEquals("Pogoń Szczecin", LocalTeams.simplify("Pogoń Szczecin"));
    }
}
