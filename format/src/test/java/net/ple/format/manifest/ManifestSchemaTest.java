package net.ple.format.manifest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import com.networknt.schema.ValidationMessage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.Set;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Keeps docs/format/manifest.schema.json honest: every valid vector must satisfy the schema. (The schema is a
 * helper; it cannot express every rule, so invalid vectors are not required to fail it.)
 */
class ManifestSchemaTest {

    private static JsonSchema schema;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @BeforeAll
    static void loadSchema() throws IOException {
        Path file = Paths.get(System.getProperty("ple.schemaFile", "../docs/format/manifest.schema.json"));
        try (InputStream in = Files.newInputStream(file)) {
            schema = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012).getSchema(in);
        }
    }

    static java.util.stream.Stream<org.junit.jupiter.params.provider.Arguments> valid() throws Exception {
        return ManifestVectorsTest.valid();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("valid")
    void validVectorsSatisfyTheSchema(String name, Path file) throws IOException {
        JsonNode json = MAPPER.readTree(file.toFile());
        Set<ValidationMessage> errors = schema.validate(json);
        assertEquals(Collections.emptySet(), errors, name);
    }

    @Test
    void schemaRejectsObviousViolations() throws IOException {
        JsonNode bad = MAPPER.readTree("{\"formatVersion\":2,\"id\":\"Bad\",\"intercept\":[]}");
        assertFalse(schema.validate(bad).isEmpty());
    }
}
