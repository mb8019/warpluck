package io.github.mb8019.warpluck.broadcast;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 실제 응답을 줄여 둔 자료 (src/test/resources/broadcast, 2026-11-02에 받은 것) */
final class Fixtures {

    private Fixtures() {
    }

    static String text(String name) {
        try {
            return Files.readString(Path.of("src/test/resources/broadcast", name), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static JsonNode json(String name) {
        return JsonMapper.shared().readTree(text(name));
    }
}
