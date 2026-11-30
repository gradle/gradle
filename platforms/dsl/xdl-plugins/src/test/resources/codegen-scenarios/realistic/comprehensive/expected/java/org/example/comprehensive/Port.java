package org.example.comprehensive;

import org.gradle.api.xdl.ConfigurationNode;

public record Port(int value) {
    public static Port from(ConfigurationNode node$) {
        return new Port(node$.asInt());
    }
}
