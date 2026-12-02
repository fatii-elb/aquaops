package ma.aquaops.detection.rules.dynamic;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import java.io.IOException;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class DetectionRuleSchemaTests {

    private static final Path CONTRACTS =
            Path.of("..", "..", "contracts", "detection");
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final JsonSchema SCHEMA = loadSchema();

    @Test
    void acceptsValidRuleExample() throws IOException {
        JsonNode rule = MAPPER.readTree(
                CONTRACTS.resolve("examples/rule-valid-leak.v1.json").toFile());

        var errors = SCHEMA.validate(rule);

        assertTrue(errors.isEmpty(), errors.toString());
    }

    @Test
    void rejectsInvalidRuleExample() throws IOException {
        JsonNode rule = MAPPER.readTree(
                CONTRACTS.resolve("examples/rule-invalid-operator.v1.json").toFile());

        var errors = SCHEMA.validate(rule);

        assertTrue(!errors.isEmpty());
    }

    private static JsonSchema loadSchema() {
        try {
            JsonNode schema = MAPPER.readTree(
                    CONTRACTS.resolve("rule.v1.schema.json").toFile());
            return JsonSchemaFactory.getInstance(
                    SpecVersion.VersionFlag.V202012).getSchema(schema);
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }
}
