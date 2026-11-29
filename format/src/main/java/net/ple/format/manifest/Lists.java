package net.ple.format.manifest;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Defensive-copy helpers for the immutable manifest model. */
final class Lists {

    private Lists() {
    }

    static <T> List<T> copy(List<T> list) {
        if (list == null || list.isEmpty()) {
            return Collections.emptyList();
        }
        for (T t : list) {
            if (t == null) {
                throw new IllegalArgumentException("List must not contain null");
            }
        }
        return Collections.unmodifiableList(new ArrayList<T>(list));
    }

    static <T> T require(T value, String name) {
        if (value == null) {
            throw new IllegalArgumentException(name + " must not be null");
        }
        return value;
    }
}
