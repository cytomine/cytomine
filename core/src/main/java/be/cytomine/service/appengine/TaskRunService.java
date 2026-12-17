package be.cytomine.service.appengine;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.cytomine.common.exceptions.AppEngineException;
import org.cytomine.common.exceptions.ForbiddenException;
import org.cytomine.common.exceptions.MiddlewareException;
import org.cytomine.common.exceptions.ObjectNotFoundException;
import org.cytomine.common.exceptions.WrongArgumentException;
import org.cytomine.common.repository.model.command.payload.response.UserResponse;
import org.locationtech.jts.geom.Envelope;
import org.locationtech.jts.geom.Geometry;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.util.StreamUtils;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.ResponseExtractor;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.UriComponentsBuilder;

import be.cytomine.domain.annotation.AnnotationLayer;
import be.cytomine.domain.appengine.CropOffset;
import be.cytomine.domain.appengine.InputPreparationFailure;
import be.cytomine.domain.appengine.TaskRun;
import be.cytomine.domain.appengine.TaskRunEvent;
import be.cytomine.domain.appengine.TaskRunEventCode;
import be.cytomine.domain.appengine.TaskRunLayer;
import be.cytomine.domain.image.ImageInstance;
import be.cytomine.domain.ontology.AnnotationDomain;
import be.cytomine.domain.ontology.UserAnnotation;
import be.cytomine.domain.project.Project;
import be.cytomine.dto.UserSummary;
import be.cytomine.dto.appengine.task.TaskRunDetail;
import be.cytomine.dto.appengine.task.TaskRunOutputResponse;
import be.cytomine.dto.appengine.task.TaskRunResponse;
import be.cytomine.dto.appengine.task.TaskRunValue;
import be.cytomine.dto.appengine.task.output.CollectionOutput;
import be.cytomine.dto.appengine.task.output.GeometryOutput;
import be.cytomine.dto.appengine.task.output.TaskRunOutput;
import be.cytomine.dto.appengine.task.type.CollectionType;
import be.cytomine.dto.appengine.task.type.GeometryType;
import be.cytomine.dto.appengine.task.type.TaskParameterType;
import be.cytomine.dto.image.CropParameter;
import be.cytomine.repository.appengine.TaskRunLayerRepository;
import be.cytomine.repository.appengine.TaskRunRepository;
import be.cytomine.service.CurrentRoleService;
import be.cytomine.service.CurrentUserService;
import be.cytomine.service.annotation.AnnotationLayerService;
import be.cytomine.service.annotation.AnnotationService;
import be.cytomine.service.image.ImageInstanceService;
import be.cytomine.service.middleware.ImageServerService;
import be.cytomine.service.ontology.UserAnnotationService;
import be.cytomine.service.project.ProjectService;
import be.cytomine.service.security.SecurityACLService;
import be.cytomine.service.utils.GeometryService;

import static org.springframework.security.acls.domain.BasePermission.READ;

@Slf4j
@RequiredArgsConstructor
@Service
public class TaskRunService {

    private final AnnotationService annotationService;

    private final AnnotationLayerService annotationLayerService;

    private final AppEngineService appEngineService;

    private final CurrentUserService currentUserService;

    private final GeometryService geometryService;

    private final ImageInstanceService imageInstanceService;

    private final ImageServerService imageServerService;

    private final ProjectService projectService;

    private final SecurityACLService securityACLService;

    private final UserAnnotationService userAnnotationService;

    private final TaskRunRepository taskRunRepository;

    private final TaskRunLayerRepository taskRunLayerRepository;

    private final ObjectMapper objectMapper;

    private final AsyncService asyncService;

    private final TaskRunEventService taskRunEventService;

    private final CurrentRoleService currentRoleService;

    private boolean containsGeometry(TaskParameterType type) {
        if (type instanceof GeometryType) {
            return true;
        }
        if (type instanceof CollectionType collection) {
            return containsGeometry(collection.subType());
        }
        return false;
    }

    public String addTaskRun(Long projectId, String taskId, JsonNode body) {
        Project project = projectService.get(projectId);
        UserResponse currentUser = currentUserService.getCurrentUser();
        securityACLService.checkUser(currentUser);
        securityACLService.check(project, READ);
        securityACLService.checkIsNotReadOnly(project);

        String appEngineResponse = appEngineService.post(
            "/tasks/" + taskId + "/runs",
            null,
            MediaType.APPLICATION_JSON
        );

        TaskRunResponse taskRunResponse;
        try {
            taskRunResponse = objectMapper.readValue(appEngineResponse, TaskRunResponse.class);
        } catch (JsonProcessingException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Error parsing JSON response");
        }
        ImageInstance image = imageInstanceService.get(body.get("image").asLong());

        TaskRun taskRun = new TaskRun();
        taskRun.setUser(currentUserService.getCurrentUserOld());
        taskRun.setProject(project);
        taskRun.setTaskRunId(taskRunResponse.id());
        taskRun.setImage(image);
        taskRun = taskRunRepository.saveAndFlush(taskRun);

        List<TaskRunOutputResponse> taskRunOutputResponse;
        String taskOutputsResponse = appEngineService.get("/tasks/" + taskId + "/outputs");
        try {
            taskRunOutputResponse = objectMapper.readValue(taskOutputsResponse, new TypeReference<>() {});
        } catch (JsonProcessingException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Error parsing JSON response");
        }

        Set<TaskRunOutputResponse> outputResponses = taskRunOutputResponse.stream()
            .filter(output -> containsGeometry(output.type()))
            .collect(Collectors.toSet());

        for (TaskRunOutputResponse output : outputResponses) {
            String layerName = annotationLayerService.createLayerName(
                taskRunResponse.task().name(),
                taskRunResponse.task().version(),
                taskRun.getCreated()
            );
            AnnotationLayer annotationLayer = annotationLayerService.createAnnotationLayer(layerName);
            TaskRunLayer newLayer = new TaskRunLayer();
            newLayer.setAnnotationLayer(annotationLayer);
            newLayer.setTaskRun(taskRun);
            newLayer.setImage(taskRun.getImage());
            newLayer.setParameterName(output.name());
            newLayer.setDerivedFrom(output.derivedFrom());
            taskRunLayerRepository.saveAndFlush(newLayer);
        }

        // We return the App engine response.
        // Should we include information from Cytomine (project ID, user ID, created, ... ?)
        return appEngineResponse;
    }

    public void deleteAllTaskRunForTask(String taskId) {
        log.info("Deleting all task runs associated to task '{}'", taskId);

        String response = appEngineService.get("/tasks/" + taskId + "/runs");
        List<TaskRunResponse> taskRunResponses;
        try {
            taskRunResponses = objectMapper.readValue(response, new TypeReference<>() {});
        } catch (JsonProcessingException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Error parsing JSON response");
        }

        for (TaskRunResponse taskRun : taskRunResponses) {
            log.info("Delete task run '{}'", taskRun.id());
            taskRunRepository.deleteTaskRunByTaskRunId(taskRun.id());
        }

        log.info("Deleted all task runs associated to task '{}'", taskId);
    }

    public List<TaskRunDetail> getTaskRuns(Long projectId) {
        UserResponse currentUser = currentUserService.getCurrentUser();
        Project project = projectService.find(projectId)
            .orElseThrow(() -> new ObjectNotFoundException("Project", projectId));

        securityACLService.checkUser(currentUser);
        securityACLService.check(project, READ);

        List<TaskRun> taskRuns = taskRunRepository.findAllByProjectId(projectId);

        return taskRuns.stream()
            .map(taskRun -> new TaskRunDetail(
                taskRun.getProject().getId(),
                new UserSummary(
                    taskRun.getUser().getId(),
                    taskRun.getUser().getUsername(),
                    taskRun.getUser().getName()
                ),
                taskRun.getImage().getId(),
                taskRun.getTaskRunId().toString(),
                taskRun.getCreated()
            ))
            .toList();
    }

    private TaskRun checkTaskRunReadAccess(Long projectId, UUID taskRunId) {
        TaskRun taskRun = taskRunRepository.findByProjectIdAndTaskRunId(projectId, taskRunId)
            .orElseThrow(() -> new ObjectNotFoundException("TaskRun", taskRunId));

        UserResponse currentUser = currentUserService.getCurrentUser();
        Project project = projectService.get(projectId);

        securityACLService.checkUser(currentUser);
        securityACLService.check(project, READ);
        return taskRun;
    }

    public ArrayNode getEvents(Long projectId, UUID taskRunId) {
        TaskRun taskRun = checkTaskRunReadAccess(projectId, taskRunId);
        boolean includeDetails = currentRoleService.isAdminByNow(currentUserService.getCurrentUser());

        List<ObjectNode> events = new ArrayList<>();
        try {
            String uri = "task-runs/" + taskRunId + "/events" + (includeDetails ? "?includeDetails=true" : "");
            String response = appEngineService.get(uri);
            JsonNode appEngineEvents = objectMapper.readTree(response);
            if (appEngineEvents != null && appEngineEvents.isArray()) {
                appEngineEvents.forEach(event -> {
                    ObjectNode node = objectMapper.createObjectNode();
                    node.put("createdAt", event.path("createdAt").asText());
                    node.put("level", event.path("level").asText());
                    node.put("code", event.path("code").asText());
                    node.set("params", event.path("params").isObject()
                        ? event.get("params")
                        : objectMapper.createObjectNode());
                    node.put("source", "app-engine");
                    if (includeDetails && event.path("details").isObject()) {
                        node.set("details", event.get("details"));
                    }
                    events.add(node);
                });
            }
        } catch (JsonProcessingException | RestClientException e) {
            log.warn("Could not retrieve app engine events of task run {}: {}", taskRunId, e.getMessage());
        }

        for (TaskRunEvent event : taskRunEventService.getEvents(taskRun)) {
            ObjectNode node = objectMapper.createObjectNode();
            node.put("createdAt", event.getCreatedAt().toString());
            node.put("level", event.getLevel());
            node.put("code", event.getCode().name());
            node.set("params", objectMapper.valueToTree(
                event.getParams() == null ? Map.of() : event.getParams()
            ));
            node.put("source", "core");
            if (includeDetails) {
                node.set("details", objectMapper.valueToTree(
                    event.getDetails() == null ? Map.of() : event.getDetails()
                ));
            }
            events.add(node);
        }

        events.sort(Comparator.comparing(node -> parseInstant(node.path("createdAt").asText())));
        ArrayNode result = objectMapper.createArrayNode();
        events.forEach(result::add);
        return result;
    }

    private Instant parseInstant(String value) {
        try {
            return Instant.parse(value);
        } catch (DateTimeParseException e) {
            return Instant.EPOCH;
        }
    }

    public ObjectNode getLogs(Long projectId, UUID taskRunId, Integer tail) {
        checkTaskRunReadAccess(projectId, taskRunId);

        String uri = "task-runs/" + taskRunId + "/logs" + (tail == null ? "" : "?tail=" + tail);
        try {
            JsonNode logs = objectMapper.readTree(appEngineService.get(uri));
            ObjectNode result = objectMapper.createObjectNode();
            result.put("available", logs.path("available").asBoolean(false));
            result.put("content", logs.path("content").asText(""));
            return result;
        } catch (JsonProcessingException | RestClientException e) {
            log.warn("Could not retrieve logs of task run {}: {}", taskRunId, e.getMessage());
            ObjectNode result = objectMapper.createObjectNode();
            result.put("available", false);
            result.put("content", "");
            return result;
        }
    }

    private void checkTaskRun(Long projectId, UUID taskRunId) {
        Optional<TaskRun> taskRun = taskRunRepository.findByProjectIdAndTaskRunId(projectId, taskRunId);
        if (taskRun.isEmpty()) {
            throw new ObjectNotFoundException("TaskRun", taskRunId);
        }

        UserResponse currentUser = currentUserService.getCurrentUser();
        Project project = projectService.get(projectId);

        securityACLService.checkUser(currentUser);
        securityACLService.check(project, READ);
        securityACLService.checkIsNotReadOnly(project);
    }

    public List<JsonNode> batchProvisionTaskRun(List<JsonNode> provisions, Long projectId, UUID taskRunId) {
        checkTaskRun(projectId, taskRunId);
        return provisions.stream()
            .map(provision -> {
                try {
                    String parameterName = provision.get("parameterName").asText();
                    String json = provisionTaskRun(provision, projectId, taskRunId, parameterName);
                    return objectMapper.readTree(json);
                } catch (JsonProcessingException e) {
                    throw new RuntimeException(e);
                }
            })
            .toList();
    }

    private byte[] getImageAnnotation(AnnotationDomain annotation) {
        CropParameter parameters = new CropParameter();
        parameters.setComplete(true);
        parameters.setDraw(true);
        parameters.setFormat("png");
        parameters.setLocation(annotation.getWktLocation());

        try {
            ResponseEntity<byte[]> response = imageServerService.crop(annotation, parameters, null, null);

            if (!response.getStatusCode().is2xxSuccessful()) {
                throw new RuntimeException("Image server returned error status: " + response.getStatusCode());
            }

            byte[] imageData = response.getBody();
            if (imageData == null || imageData.length == 0) {
                throw new RuntimeException("Image server returned empty response for annotation " + annotation.getId());
            }

            return imageData;
        } catch (Exception e) {
            log.error("Failed to get annotation crop for annotation {}", annotation.getId(), e);
            throw new InputPreparationException(InputPreparationFailure.IMAGE_CROP_FAILED, e);
        }
    }

    private MultiValueMap<String, Object> prepareAnnotationBody(Long id, UserAnnotation annotation, Envelope bounds) {
        byte[] imageData = getImageAnnotation(annotation);

        int xOffset = (int) -bounds.getMinX();
        int yOffset = (int) -bounds.getMinY();
        Geometry shifted = geometryService.addOffset(annotation.getWktLocation(), xOffset, yOffset)
            .orElseThrow(() -> new IllegalStateException("Invalid WKT geometry"));
        String geometry = geometryService.wktToGeoJson(shifted.toText());

        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add(
            "file", new ByteArrayResource(imageData) {
                @Override
                public String getFilename() {
                    return id + ".png";
                }
            }
        );
        body.add(
            "location", new ByteArrayResource(geometry.getBytes(StandardCharsets.UTF_8)) {
                @Override
                public String getFilename() {
                    return id + ".geojson";
                }
            }
        );
        return body;
    }

    private void saveCropOffset(TaskRun taskRun, String parameterName, Envelope bounds) {
        taskRunLayerRepository.findByTaskRunAndDerivedFrom(taskRun, parameterName)
            .ifPresent(layer -> {
                layer.getOffsets().add(new CropOffset((int) bounds.getMinX(), (int) bounds.getMinY()));
                taskRunLayerRepository.saveAndFlush(layer);
            });
    }

    public String provisionTaskRun(JsonNode json, Long projectId, UUID taskRunId, String parameterName)
        throws JsonProcessingException {
        checkTaskRun(projectId, taskRunId);

        try {
            return prepareAndProvision(json, projectId, taskRunId, parameterName);
        } catch (AppEngineException | ForbiddenException e) {
            throw e;
        } catch (ResourceAccessException e) {
            failProvisioning(
                projectId,
                taskRunId,
                parameterName,
                InputPreparationFailure.APP_ENGINE_UNAVAILABLE,
                e
            );
            throw new MiddlewareException("App engine is not available");
        } catch (InputPreparationException e) {
            failProvisioning(projectId, taskRunId, parameterName, e.getReason(), e);
            throw new WrongArgumentException("Input '" + parameterName + "' could not be prepared");
        } catch (JsonProcessingException | RuntimeException e) {
            failProvisioning(projectId, taskRunId, parameterName, InputPreparationFailure.UNKNOWN, e);
            throw new WrongArgumentException("Input '" + parameterName + "' could not be prepared");
        }
    }

    private static InputPreparationException invalidGeometry() {
        return new InputPreparationException(InputPreparationFailure.INVALID_GEOMETRY);
    }

    private UserAnnotation getAnnotation(Long id) {
        UserAnnotation annotation = userAnnotationService.get(id);
        if (annotation == null) {
            throw new InputPreparationException(InputPreparationFailure.ANNOTATION_NOT_FOUND);
        }
        return annotation;
    }

    private void failProvisioning(
        Long projectId,
        UUID taskRunId,
        String parameterName,
        InputPreparationFailure reason,
        Exception cause
    ) {
        log.warn("Input '{}' of task run {} could not be prepared ({})", parameterName, taskRunId, reason, cause);
        Optional<TaskRun> taskRun = taskRunRepository.findByProjectIdAndTaskRunId(projectId, taskRunId);
        if (taskRun.isEmpty()) {
            return;
        }

        Map<String, Object> details = errorDetails(cause);
        if (reason == InputPreparationFailure.APP_ENGINE_UNAVAILABLE) {
            taskRunEventService.record(taskRun.get(), TaskRunEventCode.APP_ENGINE_UNAVAILABLE, Map.of(), details);
            return;
        }

        Map<String, Object> params = new HashMap<>();
        params.put("name", parameterName);
        params.put("reason", reason.name());
        taskRunEventService.record(taskRun.get(), TaskRunEventCode.INPUT_PREPARATION_FAILED, params, details);

        ObjectNode cancel = objectMapper.createObjectNode();
        cancel.put("desired", "FAILED");
        cancel.put("reason", TaskRunEventCode.INPUT_PREPARATION_FAILED.name());
        try {
            appEngineService.post("task-runs/" + taskRunId + "/state-actions", cancel, MediaType.APPLICATION_JSON);
        } catch (RuntimeException e) {
            log.warn("Could not cancel task run {}: {}", taskRunId, e.getMessage());
        }
    }

    private static Map<String, Object> errorDetails(Throwable cause) {
        Map<String, Object> details = new HashMap<>();
        Throwable root = cause;
        while (root != null && root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        if (cause != null) {
            details.put("error", cause.getClass().getSimpleName());
            if (cause.getMessage() != null) {
                details.put("message", cause.getMessage());
            }
        }
        if (root != null && root != cause) {
            details.put("cause", root.getClass().getSimpleName()
                + (root.getMessage() == null ? "" : ": " + root.getMessage()));
        }
        return details;
    }

    private String prepareAndProvision(JsonNode json, Long projectId, UUID taskRunId, String parameterName)
        throws JsonProcessingException {

        String uri = "task-runs/" + taskRunId + "/input-provisions/" + parameterName;
        String arrayTypeUri = uri + "/indexes";
        if (json.get("type").isObject() && json.get("type").get("id").asText().equals("array")) {
            String subtype = json.get("type").get("subType").get("id").asText();

            JsonNode value = json.get("value");
            if (!value.isNull()) {
                Long[] itemsArray = objectMapper.convertValue(value.get("ids"), Long[].class);

                if (subtype.equals("image")) {
                    String type = value.path("type").asText(null);
                    if (type == null) {
                        throw new InputPreparationException(InputPreparationFailure.INVALID_INPUT);
                    }

                    ArrayNode responseArray = objectMapper.createArrayNode();
                    for (int i = 0; i < itemsArray.length; i++) {
                        Long id = itemsArray[i];
                        if (type.equalsIgnoreCase("annotation")) {
                            UserAnnotation annotation = getAnnotation(id);
                            Envelope bounds = geometryService.getBounds(annotation.getWktLocation())
                                .orElseThrow(TaskRunService::invalidGeometry);

                            TaskRun taskRun = taskRunRepository.findByProjectIdAndTaskRunId(projectId, taskRunId)
                                .orElseThrow(() -> new ObjectNotFoundException("TaskRun", taskRunId));

                            MultiValueMap<String, Object> body = prepareAnnotationBody(id, annotation, bounds);

                            String response = provisionCollectionItem(arrayTypeUri, i, body);
                            if (response != null) {
                                JsonNode itemNode = objectMapper.readTree(response);
                                responseArray.add(itemNode);
                            }

                            saveCropOffset(taskRun, parameterName, bounds);
                        }
                        if (type.equalsIgnoreCase("image")) {
                            File wsi = downloadWsi(id);

                            MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
                            body.add("file", new FileSystemResource(wsi));

                            String response = provisionCollectionItem(arrayTypeUri, i, body);
                            if (response != null) {
                                JsonNode itemNode = objectMapper.readTree(response);
                                responseArray.add(itemNode);
                            }
                        }
                    }
                    return responseArray.toString();
                }

                if (subtype.equals("geometry")) {
                    ArrayNode responseArray = objectMapper.createArrayNode();
                    for (int i = 0; i < itemsArray.length; i++) {
                        Long annotationId = itemsArray[i];
                        UserAnnotation annotation = getAnnotation(annotationId);
                        String geoJson = geometryService.wktToGeoJson(annotation.getWktLocation());

                        ObjectNode body = objectMapper.createObjectNode();
                        body.put("value", geoJson);

                        String response = provisionCollectionItemJson(arrayTypeUri, i, body);
                        if (response != null) {
                            JsonNode itemNode = objectMapper.readTree(response);
                            responseArray.add(itemNode);
                        }
                    }
                    return responseArray.toString();
                }
            }
        }

        if (json.get("type").get("id").asText().equals("image")) {
            File wsi = null;
            JsonNode value = json.get("value");
            if (value.isNull()) {
                throw new InputPreparationException(InputPreparationFailure.INVALID_INPUT);
            }

            String type = value.path("type").asText(null);
            long id = value.path("id").asLong(0);

            if (type == null) {
                throw new InputPreparationException(InputPreparationFailure.INVALID_INPUT);
            }

            MultiValueMap<String, Object> body;
            switch (type) {
                case "annotation" -> {
                    UserAnnotation annotation = getAnnotation(id);
                    Envelope bounds = geometryService.getBounds(annotation.getWktLocation())
                        .orElseThrow(TaskRunService::invalidGeometry);

                    TaskRun taskRun = taskRunRepository.findByProjectIdAndTaskRunId(projectId, taskRunId)
                        .orElseThrow(() -> new ObjectNotFoundException("TaskRun", taskRunId));

                    saveCropOffset(taskRun, parameterName, bounds);

                    body = prepareAnnotationBody(id, annotation, bounds);
                }

                case "image" -> {
                    wsi = downloadWsi(id);
                    body = new LinkedMultiValueMap<>();
                    body.add("file", new FileSystemResource(wsi));
                }

                default -> throw new InputPreparationException(InputPreparationFailure.INVALID_INPUT);
            }

            String response = appEngineService.post(uri, body, MediaType.MULTIPART_FORM_DATA);

            if (wsi != null) {
                wsi.delete();
            }

            return response;
        }

        ObjectNode provision = json.deepCopy();
        if (provision.get("type").get("id").asText().equals("geometry")) {
            if (!provision.get("value").isNull()) {
                Long annotationId = provision.get("value").asLong();
                UserAnnotation annotation = getAnnotation(annotationId);
                provision.put("value", geometryService.wktToGeoJson(annotation.getWktLocation()));
            }
        }

        provision.remove("type");

        return appEngineService.put(uri, provision, MediaType.APPLICATION_JSON);
    }

    private String provisionCollectionItem(String arrayTypeUri, int i, MultiValueMap<String, Object> body) {
        Map<String, String> params = new HashMap<>();
        params.put("value", String.valueOf(i));

        return appEngineService.postWithParams(arrayTypeUri, body, MediaType.MULTIPART_FORM_DATA, params);
    }

    private String provisionCollectionItemJson(String arrayTypeUri, int i, ObjectNode body) {
        Map<String, String> params = new HashMap<>();
        params.put("value", String.valueOf(i));

        return appEngineService.putWithParams(arrayTypeUri, body, MediaType.APPLICATION_JSON, params);
    }

    public File downloadFile(URI uri, File destinationFile) {
        ResponseExtractor<Void> responseExtractor = response -> {
            try (InputStream in = response.getBody();
                 OutputStream out = new FileOutputStream(destinationFile)) {
                StreamUtils.copy(in, out);
                return null;
            }
        };

        new RestTemplate().execute(uri, HttpMethod.GET, null, responseExtractor);

        return destinationFile;
    }

    private File downloadWsi(Long imageId) {
        ImageInstance ii = imageInstanceService.find(imageId)
            .orElseThrow(() -> new InputPreparationException(InputPreparationFailure.IMAGE_DOWNLOAD_FAILED));

        String imagePath = URLEncoder
            .encode(ii.getBaseImage().getPath(), StandardCharsets.UTF_8)
            .replace("%2F", "/");

        URI uri = UriComponentsBuilder
            .fromUriString(imageServerService.internalImageServerURL())
            .pathSegment("image", imagePath, "export")
            .queryParam("filename", ii.getBaseImage().getOriginalFilename())
            .build()
            .toUri();

        Path filePath = Paths.get(ii.getBaseImage().getOriginalFilename());

        try {
            return downloadFile(uri, filePath.toFile());
        } catch (RuntimeException e) {
            throw new InputPreparationException(InputPreparationFailure.IMAGE_DOWNLOAD_FAILED, e);
        }
    }

    public String provisionBinaryData(MultipartFile file, Long projectId, UUID taskRunId, String parameterName) {
        checkTaskRun(projectId, taskRunId);

        String uri = "task-runs/" + taskRunId + "/input-provisions/" + parameterName;

        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("file", file.getResource());

        try {
            return appEngineService.put(uri, body, MediaType.MULTIPART_FORM_DATA);
        } catch (ResourceAccessException e) {
            failProvisioning(
                projectId,
                taskRunId,
                parameterName,
                InputPreparationFailure.APP_ENGINE_UNAVAILABLE,
                e
            );
            throw new MiddlewareException("App engine is not available");
        }
    }

    public String getTaskRun(Long projectId, UUID taskRunId) {
        checkTaskRun(projectId, taskRunId);
        return appEngineService.get("task-runs/" + taskRunId);
    }

    public String postStateAction(JsonNode body, Long projectId, UUID taskRunId) {
        checkTaskRun(projectId, taskRunId);
        return appEngineService.post("task-runs/" + taskRunId + "/state-actions", body, MediaType.APPLICATION_JSON);
    }

    private void processGeometryValue(
        CollectionOutput collection,
        AnnotationLayer annotationLayer,
        TaskRunLayer taskRunLayer,
        int index
    ) {
        List<CollectionOutput.IndexedTaskRunOutput> items = collection.value();
        if (items == null || items.isEmpty()) {
            return;
        }

        switch (collection.subType()) {
            case "GEOMETRY" -> {
                List<CropOffset> offsets = taskRunLayer.getOffsets();
                CropOffset offset = index < offsets.size() ? offsets.get(index) : new CropOffset();

                for (CollectionOutput.IndexedTaskRunOutput item : items) {
                    if (item.value() instanceof GeometryOutput geometryOutput) {
                        Geometry parsedGeometry = geometryService.addOffset(
                                geometryOutput.value(),
                                offset.getX(),
                                offset.getY()
                            )
                            .orElseThrow(() -> new IllegalStateException("Invalid WKT geometry"));
                        annotationService.createAnnotation(annotationLayer, parsedGeometry.toString());
                    }
                }
            }
            case "ARRAY" -> {
                for (int i = 0; i < items.size(); i++) {
                    if (items.get(i).value() instanceof CollectionOutput nestedCollection) {
                        processGeometryValue(nestedCollection, annotationLayer, taskRunLayer, i);
                    }
                }
            }
            default -> throw new IllegalArgumentException("Unsupported collection subtype: " + collection.subType());
        }
    }

    private boolean hasGeometrySubType(TaskRunOutput output) {
        if (!(output instanceof CollectionOutput collectionOutput)) {
            return false;
        }

        return switch (collectionOutput.subType()) {
            case "GEOMETRY" -> true;
            case "ARRAY" -> collectionOutput.value().stream()
                .map(CollectionOutput.IndexedTaskRunOutput::value)
                .anyMatch(this::hasGeometrySubType);
            default -> false;
        };
    }

    public String getOutputs(Long projectId, UUID taskRunId) {
        checkTaskRun(projectId, taskRunId);

        String response = appEngineService.get("task-runs/" + taskRunId + "/outputs");
        List<TaskRunOutput> taskRunOutputs = appEngineService.getTaskRunOutputs(taskRunId);

        TaskRun taskRun = taskRunRepository.findByProjectIdAndTaskRunId(projectId, taskRunId)
            .orElseThrow(() -> new ObjectNotFoundException("TaskRun", taskRunId));

        List<TaskRunValue> outputs;
        try {
            outputs = objectMapper.readValue(response, new TypeReference<>() {});
        } catch (JsonProcessingException e) {
            throw new ObjectNotFoundException("Outputs from", taskRunId);
        }

        // pull the images and store them in the project
        asyncService.launchImageAdditionJob(outputs, projectId, currentUserService.getCurrentUserOld(), taskRun);

        String taskRunData = appEngineService.get("task-runs/" + taskRunId);
        TaskRunResponse taskRunResponse;
        try {
            taskRunResponse = objectMapper.readValue(taskRunData, TaskRunResponse.class);
        } catch (JsonProcessingException e) {
            throw new ObjectNotFoundException("Task run", taskRunId);
        }

        String layerName = annotationLayerService.createLayerName(
            taskRunResponse.task().name(),
            taskRunResponse.task().version(),
            taskRun.getCreated()
        );
        AnnotationLayer annotationLayer = annotationLayerService.createAnnotationLayer(layerName);
        if (!annotationLayer.getAnnotations().isEmpty()) {
            return response;
        }

        Set<TaskRunLayer> taskRunLayers = taskRunLayerRepository.findAllByTaskRunAndImage(taskRun, taskRun.getImage());
        Map<String, TaskRunLayer> layersByParameterName = taskRunLayers.stream()
            .collect(Collectors.toMap(TaskRunLayer::getParameterName, Function.identity()));

        Set<GeometryOutput> geometries = taskRunOutputs.stream()
            .filter(GeometryOutput.class::isInstance)
            .map(GeometryOutput.class::cast)
            .collect(Collectors.toSet());

        boolean importFailed = false;
        for (GeometryOutput geometry : geometries) {
            try {
                CropOffset offset = Optional.ofNullable(layersByParameterName.get(geometry.parameterName()))
                    .filter(layer -> !layer.getOffsets().isEmpty())
                    .map(layer -> layer.getOffsets().getFirst())
                    .orElseGet(() -> new CropOffset(0, 0));
                Geometry parsedGeometry = geometryService.addOffset(geometry.value(), offset.getX(), offset.getY())
                    .orElseThrow(() -> new IllegalStateException("Invalid WKT geometry"));
                annotationService.createAnnotation(annotationLayer, parsedGeometry.toString());
                recordResultsImport(taskRun, geometry.parameterName(), null);
            } catch (RuntimeException e) {
                log.warn("Could not import output '{}' of task run {}", geometry.parameterName(), taskRunId, e);
                recordResultsImport(taskRun, geometry.parameterName(), e);
                importFailed = true;
            }
        }

        List<CollectionOutput> arrays = taskRunOutputs.stream()
            .filter(this::hasGeometrySubType)
            .map(CollectionOutput.class::cast)
            .toList();

        for (CollectionOutput geometryCollection : arrays) {
            try {
                TaskRunLayer matchedLayer = layersByParameterName.get(geometryCollection.parameterName());
                processGeometryValue(geometryCollection, annotationLayer, matchedLayer, 0);
                recordResultsImport(taskRun, geometryCollection.parameterName(), null);
            } catch (RuntimeException e) {
                log.warn(
                    "Could not import output '{}' of task run {}",
                    geometryCollection.parameterName(),
                    taskRunId,
                    e
                );
                recordResultsImport(taskRun, geometryCollection.parameterName(), e);
                importFailed = true;
            }
        }

        if (importFailed) {
            throw new MiddlewareException("Results could not be imported");
        }

        return response;
    }

    private void recordResultsImport(TaskRun taskRun, String parameterName, Exception failure) {
        if (failure == null) {
            taskRunEventService.record(taskRun, TaskRunEventCode.RESULTS_IMPORTED, Map.of("name", parameterName));
            return;
        }
        taskRunEventService.record(
            taskRun,
            TaskRunEventCode.RESULTS_IMPORT_FAILED,
            Map.of("name", parameterName),
            errorDetails(failure)
        );
    }

    public String getInputs(Long projectId, UUID taskRunId) {
        checkTaskRun(projectId, taskRunId);
        return appEngineService.get("task-runs/" + taskRunId + "/inputs");
    }

    public void getTaskRunIOParameter(
        Long projectId,
        UUID taskRunId,
        String parameterName,
        String type,
        OutputStream outputStream
    ) {
        checkTaskRun(projectId, taskRunId);
        appEngineService.getStreamedFile("task-runs/" + taskRunId + "/" + type + "/" + parameterName, outputStream);
    }
}
