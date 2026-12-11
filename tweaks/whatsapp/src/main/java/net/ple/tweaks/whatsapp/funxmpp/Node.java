package net.ple.tweaks.whatsapp.funxmpp;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A FunXMPP protocol tree node (WhatsApp 2.11 stanza). A node has a tag, string attributes, and either a byte
 * payload ({@link #data}) or a list of child nodes — never both non-empty in a well-formed stanza, matching the
 * client's {@code com.whatsapp.tw}.
 */
public final class Node {

    private final String tag;
    private final Map<String, String> attributes;
    private final List<Node> children;
    private final byte[] data;

    public Node(String tag, Map<String, String> attributes, List<Node> children, byte[] data) {
        if (tag == null) {
            throw new IllegalArgumentException("tag must not be null");
        }
        this.tag = tag;
        this.attributes = attributes == null ? new LinkedHashMap<String, String>()
                : new LinkedHashMap<String, String>(attributes);
        this.children = children == null ? new ArrayList<Node>() : new ArrayList<Node>(children);
        this.data = data;
    }

    public static Node of(String tag) {
        return new Node(tag, null, null, null);
    }

    public String tag() {
        return tag;
    }

    public Map<String, String> attributes() {
        return Collections.unmodifiableMap(attributes);
    }

    public String attr(String name) {
        return attributes.get(name);
    }

    public Node setAttr(String name, String value) {
        attributes.put(name, value);
        return this;
    }

    public List<Node> children() {
        return Collections.unmodifiableList(children);
    }

    public Node addChild(Node child) {
        children.add(child);
        return this;
    }

    /** The first child with the given tag, or null. */
    public Node child(String childTag) {
        for (Node c : children) {
            if (c.tag.equals(childTag)) {
                return c;
            }
        }
        return null;
    }

    public byte[] data() {
        return data;
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder("<").append(tag);
        for (Map.Entry<String, String> e : attributes.entrySet()) {
            sb.append(' ').append(e.getKey()).append("=\"").append(e.getValue()).append('"');
        }
        if (children.isEmpty() && (data == null || data.length == 0)) {
            return sb.append("/>").toString();
        }
        sb.append('>');
        for (Node c : children) {
            sb.append(c);
        }
        if (data != null && data.length > 0) {
            sb.append('#').append(data.length).append('B');
        }
        return sb.append("</").append(tag).append('>').toString();
    }
}
