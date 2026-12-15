package be.cytomine.appengine.services;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import com.networknt.schema.Error;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import be.cytomine.appengine.dto.responses.errors.AppEngineError;
import be.cytomine.appengine.dto.responses.errors.ErrorBuilder;
import be.cytomine.appengine.dto.responses.errors.ErrorCode;
import be.cytomine.appengine.dto.responses.errors.details.ParameterError;
import be.cytomine.appengine.exceptions.ValidationException;
import be.cytomine.appengine.models.task.Task;
import be.cytomine.appengine.repositories.TaskRepository;

@Slf4j
@RequiredArgsConstructor
@Service
public class TaskValidationService {

    private final TaskRepository repository;

    public void checkIsNotDuplicate(JsonNode descriptorFileAsJson) throws ValidationException {
        Task found = repository.findByNamespaceAndVersion(
            descriptorFileAsJson.get("namespace").textValue(),
            descriptorFileAsJson.get("version").textValue()
        );
        if (found != null) {
            AppEngineError error = ErrorBuilder.build(ErrorCode.INTERNAL_TASK_EXISTS);
            throw new ValidationException(error, false, true);
        }
    }

    @NotNull
    private static AppEngineError buildErrorFromValidationMessage(Error message) {
        String location = message.getInstanceLocation() == null
            ? ""
            : message.getInstanceLocation().toString();
        String parameterPathInSchema = location.replaceFirst("^/", "").replace("/", ".");
        ParameterError parameterError = new ParameterError(parameterPathInSchema);
        String formattedMessage = message.getMessage() == null ? "" : message.getMessage();
        AppEngineError error = ErrorBuilder.buildWithMessage(
            ErrorCode.INTERNAL_PARAMETER_SCHEMA_VALIDATION_ERROR,
            formattedMessage,
            parameterError
        );
        return error;
    }

    private static Schema getDescriptorJsonSchemaV7() throws ValidationException {
        ClassPathResource resource = new ClassPathResource("/schemas/tasks/task.v0.json");

        JsonNode schemaJson;
        try (InputStream inputStream = resource.getInputStream()) {
            String content = new String(inputStream.readAllBytes(), StandardCharsets.UTF_8);
            ObjectMapper mapper = new ObjectMapper();
            schemaJson = mapper.readTree(content);
        } catch (IOException | JacksonException e) {
            AppEngineError error = ErrorBuilder.build(
                ErrorCode.INTERNAL_DESCRIPTOR_EXTRACTION_FAILED
            );
            throw new ValidationException(error, true);
        }

        SchemaRegistry schemaFactory = SchemaRegistry.withDefaultDialect(
            SpecificationVersion.DRAFT_7
        );
        return schemaFactory.getSchema(schemaJson);
    }

    public void validateDescriptorFile(JsonNode descriptorFileAsJson) throws ValidationException {
        List<Error> errors = getDescriptorJsonSchemaV7()
            .validate(descriptorFileAsJson);
        // prepare an error list just in case
        List<AppEngineError> multipleErrors = new ArrayList<>();
        for (Error message : errors) {
            AppEngineError error = buildErrorFromValidationMessage(message);
            multipleErrors.add(error);
        }

        if (!multipleErrors.isEmpty()) {
            AppEngineError error = ErrorBuilder.buildSchemaValidationError(multipleErrors);
            throw new ValidationException(error);
        }
    }
}
