package net.ple.tweaks.spotify;

/**
 * Spotify's own first Ogg page: one packet starting with 0x81 that tells the player the length of the song, where each
 * hundredth of it lies in the file (without it the song cannot be seeked) and how loud it is.
 */
final class OggHeader {
    static final int SIZE = 167;
    /** The stream number of the converted files; the player wants the same one on this page. */
    static final int SERIAL = 81;
    static final int SAMPLE_RATE = 44100;
    /** Step sizes a one-byte code of the seek table stands for, in 65536ths of the data. */
    private static final int[] STEPS = {
        0, 112, 197, 327, 374, 394, 407, 417, 425, 433, 439, 444, 449, 454, 458, 462, 466, 470,
        473, 477, 480, 483, 486, 489, 491, 494, 497, 499, 502, 504, 506, 509, 511, 513, 515, 517,
        519, 521, 523, 525, 527, 529, 531, 533, 535, 537, 538, 540, 542, 544, 545, 547, 549, 550,
        552, 554, 555, 557, 558, 560, 562, 563, 565, 566, 568, 569, 571, 572, 574, 575, 577, 578,
        580, 581, 583, 584, 585, 587, 588, 590, 591, 593, 594, 595, 597, 598, 599, 601, 602, 604,
        605, 606, 608, 609, 610, 612, 613, 615, 616, 617, 619, 620, 621, 623, 624, 625, 627, 628,
        629, 631, 632, 634, 635, 636, 638, 639, 640, 642, 643, 644, 646, 647, 649, 650, 651, 653,
        654, 655, 657, 658, 660, 661, 662, 664, 665, 667, 668, 669, 671, 672, 674, 675, 677, 678,
        679, 681, 682, 684, 685, 687, 688, 690, 691, 693, 694, 696, 697, 699, 700, 702, 704, 705,
        707, 708, 710, 712, 713, 715, 716, 718, 720, 721, 723, 725, 727, 728, 730, 732, 734, 735,
        737, 739, 741, 743, 745, 747, 748, 750, 752, 754, 756, 758, 760, 763, 765, 767, 769, 771,
        773, 776, 778, 780, 782, 785, 787, 790, 792, 795, 797, 800, 803, 805, 808, 811, 814, 817,
        820, 823, 826, 829, 833, 836, 840, 843, 847, 851, 855, 859, 863, 868, 872, 877, 882, 887,
        893, 898, 904, 911, 918, 925, 933, 941, 951, 961, 972, 985, 1000, 1017, 1039, 1067, 1108, 1183,
        1520, 2658, 4666, 8191
    };

    private static final int[] CRC = new int[256];

    static {
        for (int i = 0; i < 256; i++) {
            int c = i << 24;
            for (int k = 0; k < 8; k++) {
                c = c < 0 ? c << 1 ^ 0x04c11db7 : c << 1;
            }
            CRC[i] = c;
        }
    }

    private OggHeader() {
    }

    /** {@code at[i]}: where i hundredths of the song begin, in 65536ths of {@code bytes}. */
    static byte[] page(int samples, int bytes, int[] at, float gain) {
        byte[] page = new byte[SIZE];
        System.arraycopy(new byte[] {'O', 'g', 'g', 'S', 0, 6}, 0, page, 0, 6);
        le(page, 14, SERIAL);
        page[26] = 1;
        page[27] = (byte) 139;
        int p = 28;
        page[p++] = (byte) 0x81;
        // {u16 length, type 0, u32 samples, u32 bytes, 101 step codes}
        page[p] = 110;
        le(page, p + 3, samples);
        le(page, p + 7, bytes);
        int sum = 0;
        for (int i = 0; i <= 100; i++) {
            int code = i == 0 ? 0 : code(at[i] - sum);
            sum += STEPS[code];
            page[p + 11 + i] = (byte) code;
        }
        p += 112;
        // {u16 length, type 1, track gain, track peak, album gain, album peak}
        page[p] = 17;
        page[p + 2] = 1;
        le(page, p + 3, Float.floatToIntBits(gain));
        le(page, p + 7, Float.floatToIntBits(1f));
        le(page, p + 11, Float.floatToIntBits(gain));
        le(page, p + 15, Float.floatToIntBits(1f));
        le(page, 22, crc(page));
        return page;
    }

    private static int code(int step) {
        int i = 0;
        while (i < 255 && STEPS[i + 1] <= step) {
            i++;
        }
        return i < 255 && STEPS[i + 1] - step < step - STEPS[i] ? i + 1 : i;
    }

    static void le(byte[] b, int at, int v) {
        for (int i = 0; i < 4; i++) {
            b[at + i] = (byte) (v >>> 8 * i);
        }
    }

    static int crc(byte[] b) {
        int c = 0;
        for (byte x : b) {
            c = c << 8 ^ CRC[(c >>> 24 ^ x) & 0xff];
        }
        return c;
    }
}
