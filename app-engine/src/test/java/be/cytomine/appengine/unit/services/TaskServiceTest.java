package be.cytomine.appengine.unit.services;

import java.io.InputStream;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.io.ClassPathResource;

import be.cytomine.appengine.dto.handlers.filestorage.Storage;
import be.cytomine.appengine.dto.inputs.task.TaskAuthor;
import be.cytomine.appengine.dto.inputs.task.TaskDescription;
import be.cytomine.appengine.dto.inputs.task.TaskRun;
import be.cytomine.appengine.exceptions.FileStorageException;
import be.cytomine.appengine.exceptions.RegistryException;
import be.cytomine.appengine.exceptions.RunTaskServiceException;
import be.cytomine.appengine.exceptions.SchedulingException;
import be.cytomine.appengine.exceptions.TaskNotFoundException;
import be.cytomine.appengine.exceptions.TaskServiceException;
import be.cytomine.appengine.handlers.RegistryHandler;
import be.cytomine.appengine.handlers.SchedulerHandler;
import be.cytomine.appengine.handlers.StorageData;
import be.cytomine.appengine.handlers.StorageHandler;
import be.cytomine.appengine.mapper.TaskMapper;
import be.cytomine.appengine.models.task.Author;
import be.cytomine.appengine.models.task.Run;
import be.cytomine.appengine.models.task.Task;
import be.cytomine.appengine.repositories.RunRepository;
import be.cytomine.appengine.repositories.TaskRepository;
import be.cytomine.appengine.services.RunEventService;
import be.cytomine.appengine.services.RunService;
import be.cytomine.appengine.services.TaskService;
import be.cytomine.appengine.services.TaskValidationService;
import be.cytomine.appengine.states.TaskRunState;
import be.cytomine.appengine.utils.TaskUtils;
import be.cytomine.appengine.utils.TestTaskBuilder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
public class TaskServiceTest {

    @Mock
    private RegistryHandler registryHandler;

    @Mock
    private SchedulerHandler schedulerHandler;

    @Mock
    private StorageHandler storageHandler;

    @Mock
    private RunRepository runRepository;

    @Mock
    private RunService runService;

    @Mock
    private TaskMapper taskMapper;

    @Mock
    private TaskRepository taskRepository;

    @Mock
    private TaskValidationService taskValidationService;

    @Mock
    private RunEventService runEventService;

    @InjectMocks
    private TaskService taskService;

    private static Task task;

    @BeforeAll
    public static void setUp() {
        task = TaskUtils.createTestTask(false);
    }

    private void stubTaskMapper() {
        Author author = task.getAuthors().iterator().next();
        TaskAuthor mappedAuthor = new TaskAuthor(
            author.getFirstName(),
            author.getLastName(),
            author.getOrganization(),
            author.getEmail(),
            author.isContact()
        );
        TaskDescription expectedTaskDescription = new TaskDescription(
            task.getIdentifier(),
            task.getName(),
            task.getNamespace(),
            task.getVersion(),
            Optional.ofNullable(task.getDescription()),
            Set.of(mappedAuthor)
        );
        when(taskMapper.toTaskDescription(any(Task.class))).thenReturn(expectedTaskDescription);
    }

    @DisplayName("Successfully upload a task bundle")
    @Test
    public void uploadTaskShouldUploadTaskBundle() throws Exception {
        stubTaskMapper();
        // Load test ZIP file from resources
        ClassPathResource resource = TestTaskBuilder.buildCustomImageLocationTask();
        InputStream inputStream = resource.getInputStream();

        Optional<TaskDescription> result = taskService.uploadTask(inputStream);

        assertTrue(result.isPresent());
        verify(storageHandler, times(1)).createStorage(any(Storage.class));
        verify(storageHandler, times(1)).saveStorageData(any(Storage.class), any(StorageData.class));
        verify(registryHandler, times(1)).pushImage(any(InputStream.class), any(String.class));
        verify(taskRepository, times(1)).save(any(Task.class));
    }

    @DisplayName("Successfully retrieve the descriptor by namespace and version")
    @Test
    public void retrieveYmlDescriptorByNamespaceAndVersionShouldReturnDescriptor() throws Exception {
        String namespace = "namespace";
        String version = "version";
        StorageData mockStorageData = new StorageData("descriptor.yml", "storageReference");
        when(taskRepository.findByNamespaceAndVersion(namespace, version)).thenReturn(task);
        when(storageHandler.readStorageData(any(StorageData.class))).thenReturn(mockStorageData);

        StorageData result = taskService.retrieveYmlDescriptor(namespace, version);

        assertNotNull(result);
        assertEquals("descriptor.yml", result.peek().getName());
        assertEquals("storageReference", result.peek().getStorageId());
        verify(taskRepository, times(1)).findByNamespaceAndVersion(namespace, version);
        verify(storageHandler, times(1)).readStorageData(any(StorageData.class));
    }

    @DisplayName("Fail to retrieve the descriptor by namespace and version and throw TaskNotFoundException")
    @Test
    public void retrieveYmlDescriptorByNamespaceAndVersionShouldThrowTaskNotFoundException() throws Exception {
        String namespace = "namespace";
        String version = "version";
        when(taskRepository.findByNamespaceAndVersion(namespace, version)).thenReturn(null);

        TaskNotFoundException exception = assertThrows(
            TaskNotFoundException.class,
            () -> taskService.retrieveYmlDescriptor(namespace, version)
        );
        assertEquals("task not found", exception.getMessage());
        verify(taskRepository, times(1)).findByNamespaceAndVersion(namespace, version);
        verify(storageHandler, times(0)).readStorageData(any(StorageData.class));
    }

    @DisplayName("Fail to retrieve the descriptor by namespace and version and throw FileStorageException")
    @Test
    public void retrieveYmlDescriptorByNamespaceAndVersionShouldThrowFileStorageException() throws Exception {
        String namespace = "namespace";
        String version = "version";
        when(taskRepository.findByNamespaceAndVersion(namespace, version)).thenReturn(task);
        when(storageHandler.readStorageData(any(StorageData.class)))
            .thenThrow(new FileStorageException("File error"));

        TaskServiceException exception = assertThrows(
            TaskServiceException.class,
            () -> taskService.retrieveYmlDescriptor(namespace, version)
        );
        assertInstanceOf(FileStorageException.class, exception.getCause());
        verify(taskRepository, times(1)).findByNamespaceAndVersion(namespace, version);
        verify(storageHandler, times(1)).readStorageData(any(StorageData.class));
    }

    @DisplayName("Successfully retrieve the descriptor by ID")
    @Test
    public void retrieveYmlDescriptorByIdShouldReturnDescriptor() throws Exception {
        String id = "d9aad8ab-210c-48fa-8d94-6b03e8776a55";
        StorageData mockStorageData = new StorageData("descriptor.yml", "storageReference");
        when(taskRepository.findById(UUID.fromString(id))).thenReturn(Optional.of(task));
        when(storageHandler.readStorageData(any(StorageData.class))).thenReturn(mockStorageData);

        StorageData result = taskService.retrieveYmlDescriptor(id);

        assertNotNull(result);
        assertEquals("descriptor.yml", result.peek().getName());
        assertEquals("storageReference", result.peek().getStorageId());
        verify(taskRepository, times(1)).findById(UUID.fromString(id));
        verify(storageHandler, times(1)).readStorageData(any(StorageData.class));
    }

    @DisplayName("Fail to retrieve the descriptor by ID and throw TaskNotFoundException")
    @Test
    public void retrieveYmlDescriptorByIdShouldThrowTaskNotFoundException() throws Exception {
        when(taskRepository.findById(task.getIdentifier())).thenReturn(Optional.empty());

        TaskNotFoundException exception = assertThrows(
            TaskNotFoundException.class,
            () -> taskService.retrieveYmlDescriptor(task.getIdentifier().toString())
        );
        assertEquals("task not found", exception.getMessage());
        verify(taskRepository, times(1)).findById(task.getIdentifier());
        verify(storageHandler, times(0)).readStorageData(any(StorageData.class));
    }

    @DisplayName("Fail to retrieve the descriptor by ID and throw FileStorageException")
    @Test
    public void retrieveYmlDescriptorByIdShouldThrowFileStorageException() throws Exception {
        when(taskRepository.findById(task.getIdentifier())).thenReturn(Optional.of(task));
        when(storageHandler.readStorageData(any(StorageData.class)))
            .thenThrow(new FileStorageException("File error"));

        TaskServiceException exception = assertThrows(
            TaskServiceException.class,
            () -> taskService.retrieveYmlDescriptor(task.getIdentifier().toString())
        );
        assertInstanceOf(FileStorageException.class, exception.getCause());
        verify(taskRepository, times(1)).findById(task.getIdentifier());
        verify(storageHandler, times(1)).readStorageData(any(StorageData.class));
    }

    @DisplayName("Successfully retrieve the task description by ID")
    @Test
    void retrieveTaskDescriptionByIdShouldReturnTaskDescription() {
        stubTaskMapper();
        when(taskRepository.findById(task.getIdentifier())).thenReturn(Optional.of(task));

        Optional<TaskDescription> result = taskService.retrieveTaskDescription(task.getIdentifier().toString());

        assertTrue(result.isPresent());
        assertEquals(Optional.of("Test Task Description"), result.get().description());
        verify(taskRepository, times(1)).findById(task.getIdentifier());
    }

    @DisplayName("Fail to retrieve the task description by ID")
    @Test
    void retrieveTaskDescriptionByIdShouldReturnEmpty() {
        when(taskRepository.findById(task.getIdentifier())).thenReturn(Optional.empty());

        Optional<TaskDescription> result = taskService.retrieveTaskDescription(task.getIdentifier().toString());

        assertFalse(result.isPresent());
        verify(taskRepository, times(1)).findById(task.getIdentifier());
    }

    @DisplayName("Successfully retrieve the task description by namespace and version")
    @Test
    void retrieveTaskDescriptionByNamespaceAndVersionShouldReturnTaskDescription() {
        stubTaskMapper();
        when(taskRepository.findByNamespaceAndVersion(task.getNamespace(), task.getVersion())).thenReturn(task);

        Optional<TaskDescription> result = taskService.retrieveTaskDescription(task.getNamespace(), task.getVersion());

        assertTrue(result.isPresent());
        assertEquals(Optional.of("Test Task Description"), result.get().description());
        verify(taskRepository, times(1)).findByNamespaceAndVersion(task.getNamespace(), task.getVersion());
    }

    @DisplayName("Fail to retrieve the task description by namespace and version")
    @Test
    void retrieveTaskDescriptionByNamespaceAndVersionShouldReturnEmpty() {
        when(taskRepository.findByNamespaceAndVersion(task.getNamespace(), task.getVersion())).thenReturn(null);

        Optional<TaskDescription> result = taskService.retrieveTaskDescription(task.getNamespace(), task.getVersion());

        assertFalse(result.isPresent());
        verify(taskRepository, times(1)).findByNamespaceAndVersion(task.getNamespace(), task.getVersion());
    }

    @DisplayName("Successfully retrieve all task descriptions")
    @Test
    void retrieveTaskDescriptionsShouldReturnAllTaskDescriptions() {
        List<Task> tasks = List.of(task, task);
        when(taskRepository.findAll()).thenReturn(tasks);

        List<TaskDescription> result = taskService.retrieveTaskDescriptions();

        assertEquals(tasks.size(), result.size());
        verify(taskRepository, times(1)).findAll();
    }

    @DisplayName("Successfully retrieve no task descriptions")
    @Test
    void retrieveTaskDescriptionsShouldReturnEmpty() {
        when(taskRepository.findAll()).thenReturn(List.of());

        List<TaskDescription> result = taskService.retrieveTaskDescriptions();

        assertEquals(0, result.size());
        verify(taskRepository, times(1)).findAll();
    }

    @DisplayName("Successfully create a task description")
    @Test
    void makeTaskDescriptionShouldReturnTaskDescription() {
        stubTaskMapper();

        TaskDescription result = taskService.makeTaskDescription(task);

        assertNotNull(result);
        assertEquals(task.getIdentifier(), result.id());
        assertEquals(task.getNamespace(), result.namespace());
        assertEquals(task.getVersion(), result.version());
        assertEquals(Optional.ofNullable(task.getDescription()), result.description());
    }

    @DisplayName("Successfully create a task run by ID")
    @Test
    void createRunForTaskByIdShouldReturnTaskRun() throws Exception {
        stubTaskMapper();
        when(taskRepository.findById(task.getIdentifier())).thenReturn(Optional.of(task));

        TaskRun result = taskService.createRunForTask(task.getIdentifier().toString());

        assertNotNull(result);
        assertEquals(task.getIdentifier(), result.task().id());
        assertEquals(task.getNamespace(), result.task().namespace());
        assertEquals(task.getVersion(), result.task().version());
        assertEquals(Optional.ofNullable(task.getDescription()), result.task().description());
        assertEquals(TaskRunState.CREATED, result.state());
        verify(taskRepository, times(1)).findById(task.getIdentifier());
        verify(runRepository, times(1)).saveAndFlush(any(Run.class));
    }

    @DisplayName("Fail to create a task run by ID and throw RunTaskServiceException")
    @Test
    void createRunForTaskByIdShouldThrowRunTaskServiceException() {
        when(taskRepository.findById(task.getIdentifier())).thenReturn(Optional.empty());

        String expectedMessage = "task {" + task.getIdentifier() + "} not found to associate with this run";

        RunTaskServiceException exception = assertThrows(
            RunTaskServiceException.class,
            () -> taskService.createRunForTask(task.getIdentifier().toString())
        );
        assertEquals(expectedMessage, exception.getMessage());
        verify(taskRepository, times(1)).findById(task.getIdentifier());
        verify(runRepository, times(0)).saveAndFlush(any(Run.class));
    }

    @DisplayName("Successfully create a task run by namespace and version")
    @Test
    void createRunForTaskByNamespaceAndVersionShouldReturnTaskRun() throws Exception {
        stubTaskMapper();
        when(taskRepository.findByNamespaceAndVersion(task.getNamespace(), task.getVersion())).thenReturn(task);

        TaskRun result = taskService.createRunForTask(task.getNamespace(), task.getVersion());

        assertNotNull(result);
        assertEquals(task.getIdentifier(), result.task().id());
        assertEquals(task.getNamespace(), result.task().namespace());
        assertEquals(task.getVersion(), result.task().version());
        assertEquals(Optional.ofNullable(task.getDescription()), result.task().description());
        assertEquals(TaskRunState.CREATED, result.state());
        verify(taskRepository, times(1)).findByNamespaceAndVersion(task.getNamespace(), task.getVersion());
        verify(runRepository, times(1)).saveAndFlush(any(Run.class));
    }

    @DisplayName("Fail to create a task run by namespace and version and throw RunTaskServiceException")
    @Test
    void createRunForTaskByNamespaceAndVersionShouldThrowRunTaskServiceException() {
        when(taskRepository.findByNamespaceAndVersion(task.getNamespace(), task.getVersion())).thenReturn(null);

        String expectedMessage = String.format(
            "task {%s:%s} not found to associate with this run",
            task.getNamespace(),
            task.getVersion()
        );

        RunTaskServiceException exception = assertThrows(
            RunTaskServiceException.class,
            () -> taskService.createRunForTask(task.getNamespace(), task.getVersion())
        );
        assertEquals(expectedMessage, exception.getMessage());
        verify(taskRepository, times(1)).findByNamespaceAndVersion(task.getNamespace(), task.getVersion());
        verify(runRepository, times(0)).saveAndFlush(any(Run.class));
    }

    @DisplayName("Should delete a task successfully")
    @Test
    void shouldDeleteTaskSuccessfully() throws FileStorageException, RegistryException, SchedulingException {
        taskService.deleteTask(task);

        verify(registryHandler, times(1)).deleteImage(task.getImageName());
        verify(storageHandler, times(1)).deleteStorage(any(Storage.class));
        verify(taskRepository, times(1)).deleteByNamespaceAndVersion(task.getNamespace(), task.getVersion());
    }

    @DisplayName("Should delete a task with runs successfully")
    @Test
    void shouldDeleteTaskWithRunsSuccessfully() throws FileStorageException, RegistryException, SchedulingException {
        Task mockTask = mock(Task.class);

        UUID uuid1 = UUID.randomUUID();
        UUID uuid2 = UUID.randomUUID();
        Run run1 = mock(Run.class);
        Run run2 = mock(Run.class);
        when(run1.getId()).thenReturn(uuid1);
        when(run2.getId()).thenReturn(uuid2);

        when(mockTask.getRuns()).thenReturn(Arrays.asList(run1, run2));
        when(mockTask.getNamespace()).thenReturn("test-namespace");
        when(mockTask.getVersion()).thenReturn("1.0");
        when(mockTask.getImageName()).thenReturn("test-image");
        when(mockTask.getStorageReference()).thenReturn("task-uuid-def");

        taskService.deleteTask(mockTask);

        verify(runService, times(1)).deleteStorageIfExists("task-run-inputs-" + uuid1);
        verify(runService, times(1)).deleteStorageIfExists("task-run-outputs-" + uuid1);
        verify(runService, times(1)).deleteStorageIfExists("task-run-inputs-" + uuid2);
        verify(runService, times(1)).deleteStorageIfExists("task-run-outputs-" + uuid2);

        verify(schedulerHandler, times(1)).deleteRun(run1);
        verify(schedulerHandler, times(1)).deleteRun(run2);

        verify(registryHandler, times(1)).deleteImage(mockTask.getImageName());
        verify(storageHandler, times(1)).deleteStorage(any(Storage.class));
        verify(taskRepository, times(1)).deleteByNamespaceAndVersion(mockTask.getNamespace(), mockTask.getVersion());
    }
}
