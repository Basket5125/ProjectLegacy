/*
 * Part of the YouTube 15.33-17.34 support added by Bloxxer, based on youtubelocalproxy-v15 (MIT, see
 * assets/LICENSE-youtubelocalproxy-v15.txt). Recovered from the published tweak, so local names are plain.
 */
package net.ple.tweaks.ytmodern.proto;

/**
 * A message made of fields written in the order they were added. It is for the few places where
 * the client reads a field through an extension registry (the renderer numbers of a section list
 * entry, for example) and the .proto files do not name every number.
 */
public final class RawFieldsMessage extends ProtoMessage {
    private final java.util.List<Object[]> mFields = new java.util.ArrayList<Object[]>();

    /** A field holding a message. */
    public RawFieldsMessage addMessage(int field, ProtoMessage value) {
        if (value == null) throw new NullPointerException("value");
        mFields.add(new Object[] { Integer.valueOf(field), value });
        return this;
    }

    /** A field holding an already serialized message. */
    public RawFieldsMessage addBytes(int field, byte[] value) {
        if (value == null) throw new NullPointerException("value");
        mFields.add(new Object[] { Integer.valueOf(field), value });
        return this;
    }

    /** A string field. */
    public RawFieldsMessage addString(int field, String value) {
        if (value == null) throw new NullPointerException("value");
        mFields.add(new Object[] { Integer.valueOf(field), value });
        return this;
    }

    /** A bool field. */
    public RawFieldsMessage addBool(int field, boolean value) {
        mFields.add(new Object[] { Integer.valueOf(field), Boolean.valueOf(value) });
        return this;
    }

    @Override
    public void writeTo(ProtoWriter writer) {
        for (int i = 0; i < mFields.size(); i++) {
            int field = ((Integer) mFields.get(i)[0]).intValue();
            Object value = mFields.get(i)[1];
            if (value instanceof ProtoMessage) writer.writeMessage(field, (ProtoMessage) value);
            else if (value instanceof byte[]) writer.writeBytes(field, (byte[]) value);
            else if (value instanceof Boolean) writer.writeBool(field, ((Boolean) value).booleanValue());
            else writer.writeString(field, (String) value);
        }
    }

    @Override
    public void mergeFrom(ProtoReader reader) throws java.io.IOException {
        // Only ever written by the proxy.
        while (reader.hasMore()) reader.skip(reader.readTag());
    }
}
