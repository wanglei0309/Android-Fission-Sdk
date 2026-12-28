package com.szfission.wear.demo.pay;

import java.util.Objects;

/** Implements the generated value methods of the SECORA records on the host's older Android targets. */
public final class SecoraRecordSupport {
    private SecoraRecordSupport() {}

    public static boolean valueEquals(Object record, Object other, String components) {
        if (record == other) return true;
        if (other == null || record.getClass() != other.getClass()) return false;
        for (String name : components.split(";")) {
            if (!Objects.equals(value(record, name), value(other, name))) return false;
        }
        return true;
    }

    public static int valueHashCode(Object record, String components) {
        int hash = 0;
        for (String name : components.split(";")) {
            hash = 31 * hash + Objects.hashCode(value(record, name));
        }
        return hash;
    }

    public static String valueToString(Object record, String components) {
        StringBuilder text = new StringBuilder(record.getClass().getSimpleName()).append('[');
        String separator = "";
        for (String name : components.split(";")) {
            text.append(separator).append(name).append('=').append(value(record, name));
            separator = ", ";
        }
        return text.append(']').toString();
    }

    private static Object value(Object record, String name) {
        try {
            return record.getClass().getMethod(name).invoke(record);
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException("Cannot read SECORA record component " + name, ex);
        }
    }
}
