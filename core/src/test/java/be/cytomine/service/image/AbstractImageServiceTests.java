package be.cytomine.service.image;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import org.assertj.core.api.AssertionsForClassTypes;
import org.cytomine.common.PostGisTestConfiguration;
import org.cytomine.common.exceptions.ForbiddenException;
import org.cytomine.common.exceptions.WrongArgumentException;
import org.cytomine.common.repository.model.command.payload.response.UserResponse;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;

import be.cytomine.BasicInstanceBuilder;
import be.cytomine.CytomineCoreApplication;
import be.cytomine.config.MockedUser;
import be.cytomine.config.MongoTestConfiguration;
import be.cytomine.config.WiremockRepository;
import be.cytomine.domain.image.AbstractImage;
import be.cytomine.domain.image.ImageInstance;
import be.cytomine.domain.image.UploadedFile;
import be.cytomine.domain.image.server.Storage;
import be.cytomine.domain.meta.AttachedFile;
import be.cytomine.domain.project.Project;
import be.cytomine.repository.image.UploadedFileRepository;
import be.cytomine.service.CommandService;
import be.cytomine.service.UrlApi;
import be.cytomine.service.command.TransactionService;
import be.cytomine.utils.CommandResponse;
import be.cytomine.utils.JsonObject;
import be.cytomine.utils.filters.SearchOperation;
import be.cytomine.utils.filters.SearchParameterEntry;

import static be.cytomine.authorization.AbstractAuthorizationTest.SUPERADMIN;
import static be.cytomine.authorization.AbstractAuthorizationTest.USER_ACL_READ;
import static org.assertj.core.api.AssertionsForInterfaceTypes.assertThat;

@SpringBootTest(classes = CytomineCoreApplication.class)
@AutoConfigureMockMvc
@WithMockUser(username = SUPERADMIN)
@Import({MongoTestConfiguration.class, PostGisTestConfiguration.class, WiremockRepository.class})
@Transactional
@MockedUser
public class AbstractImageServiceTests {

    @Autowired
    AbstractImageService abstractImageService;

    @Autowired
    UploadedFileRepository uploadedFileRepository;

    @Autowired
    BasicInstanceBuilder builder;

    @Autowired
    CommandService commandService;

    @Autowired
    TransactionService transactionService;

    @Autowired
    EntityManager entityManager;

    @Autowired
    ImageInstanceService imageInstanceService;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    private UrlApi urlApi;

    @Test
    void listAllImageByFilters() {
        AbstractImage abstractImage1 = builder.givenAnAbstractImage();
        abstractImage1.setOriginalFilename("karamazov");
        abstractImage1.setWidth(800);
        builder.persistAndReturn(abstractImage1);
        AbstractImage abstractImage2 = builder.givenAnAbstractImage();
        abstractImage2.setOriginalFilename("deray");
        abstractImage2.setWidth(2048);
        builder.persistAndReturn(abstractImage2);

        Page<AbstractImage> images = null;
        images = abstractImageService.list(
            null,
            new ArrayList<>(List.of(new SearchParameterEntry("originalFilename", SearchOperation.ilike, "kara"))),
            Pageable.unpaged()
        );
        assertThat(images.getContent()).contains(abstractImage1);
        assertThat(images.getContent()).doesNotContain(abstractImage2);

        images = abstractImageService.list(
            null,
            new ArrayList<>(List.of(new SearchParameterEntry("width", SearchOperation.gte, 1024))),
            Pageable.unpaged()
        );
        assertThat(images.getContent()).contains(abstractImage2);
        assertThat(images.getContent()).doesNotContain(abstractImage1);

        images = abstractImageService.list(
            null,
            new ArrayList<>(List.of(new SearchParameterEntry("width", SearchOperation.in, List.of(2048)))),
            Pageable.unpaged()
        );
        assertThat(images.getContent()).contains(abstractImage2);
        assertThat(images.getContent()).doesNotContain(abstractImage1);

        images = abstractImageService.list(
            null,
            new ArrayList<>(List.of(new SearchParameterEntry(
                "uploadedFile",
                SearchOperation.in,
                List.of(abstractImage2.getUploadedFile().getId())
            ))),
            Pageable.unpaged()
        );
        assertThat(images.getContent()).contains(abstractImage2);
        assertThat(images.getContent()).doesNotContain(abstractImage1);

        images = abstractImageService.list(
            null, new ArrayList<>(
                List.of(
                    new SearchParameterEntry("width", SearchOperation.lte, 800),
                    new SearchParameterEntry("originalFilename", SearchOperation.ilike, "kara")
                )
            ), Pageable.unpaged()
        );
        assertThat(images.getContent()).contains(abstractImage1);
        assertThat(images.getContent()).doesNotContain(abstractImage2);
    }

    @Test
    void listAllImageByProject() {
        AbstractImage abstractImageInProject = builder.givenAnAbstractImage();
        builder.persistAndReturn(abstractImageInProject);
        AbstractImage abstractImageNotInProject = builder.givenAnAbstractImage();
        builder.persistAndReturn(abstractImageNotInProject);

        Project project = builder.givenAProject();
        builder.givenAnImageInstance(abstractImageInProject, project);

        Page<AbstractImage> images = null;
        images = abstractImageService.list(project, new ArrayList<>(), Pageable.unpaged());
        assertThat(images.getContent()).contains(abstractImageInProject);
        assertThat(images.getContent()
            .stream()
            .filter(x -> Objects.equals(x.getId(), abstractImageInProject.getId()))
            .findFirst()
            .get()
            .getInProject()).isTrue();
        assertThat(images.getContent()).contains(abstractImageNotInProject);
        assertThat(images.getContent()
            .stream()
            .filter(x -> Objects.equals(x.getId(), abstractImageNotInProject.getId()))
            .findFirst()
            .get()
            .getInProject()).isFalse();
    }

    @Test
    @WithMockUser(username = USER_ACL_READ)
    void listAllImageByUserStorage() {
        UserResponse user = builder.givenUserAclRead();
        Storage storage = builder.givenAStorage(builder.getUser(user.username()));
        UploadedFile uploadedFile = builder.givenAUploadedFile();
        uploadedFile.setStorage(storage);

        AbstractImage abstractImageFromUserStorage = builder.givenAnAbstractImage();
        abstractImageFromUserStorage.setOriginalFilename("match");
        abstractImageFromUserStorage.setUploadedFile(uploadedFile);
        builder.persistAndReturn(abstractImageFromUserStorage);

        AbstractImage abstractImageFromAnotherStorage = builder.givenAnAbstractImage();
        abstractImageFromAnotherStorage.setOriginalFilename("match");
        builder.persistAndReturn(abstractImageFromAnotherStorage);

        Page<AbstractImage> images = null;
        images = abstractImageService.list(
            null,
            new ArrayList<>(List.of(new SearchParameterEntry("originalFilename", SearchOperation.ilike, "match"))),
            Pageable.unpaged()
        );
        assertThat(images.getContent()).contains(abstractImageFromUserStorage);
        assertThat(images.getContent()).doesNotContain(abstractImageFromAnotherStorage);
    }

    @Test
    void getUploadedFileByUser() {
        AbstractImage abstractImage = builder.givenAnAbstractImage();
        assertThat(abstractImage).isEqualTo(abstractImageService.get(abstractImage.getId()));
    }

    @Test
    void getUnexistingAbstractImageReturnNull() {
        AssertionsForClassTypes.assertThat(abstractImageService.get(0L)).isNull();
    }

    @Test
    void findAbstractImageWithSuccess() {
        AbstractImage abstractImage = builder.givenAnAbstractImage();
        AssertionsForClassTypes.assertThat(abstractImageService.find(abstractImage.getId()).isPresent());
        assertThat(abstractImage).isEqualTo(abstractImageService.find(abstractImage.getId()).get());
    }

    @Test
    void findUnexistingAbstractImageReturnEmpty() {
        AssertionsForClassTypes.assertThat(abstractImageService.find(0L)).isEmpty();
    }

    @Test
    void detectIfUnusedAbstractImageIsUnused() {
        AbstractImage abstractImage = builder.givenAnAbstractImage();
        assertThat(abstractImageService.isAbstractImageUsed(abstractImage.getId())).isFalse();
    }

    @Test
    void detectIfUsedAbstractImageIsUsed() {
        ImageInstance imageInstance = builder.givenAnImageInstance();
        assertThat(abstractImageService.isAbstractImageUsed(imageInstance.getBaseImage().getId())).isTrue();
    }

    @Test
    void detectIfUnusedAbstractImageIsInUnusedList() {
        AbstractImage abstractImage = builder.givenAnAbstractImage();
        assertThat(abstractImageService.listUnused()).contains(abstractImage);
    }

    @Test
    void detectIfUsedAbstractImageIsMissingFromUnusedList() {
        ImageInstance imageInstance = builder.givenAnImageInstance();
        assertThat(abstractImageService.listUnused()).doesNotContain(imageInstance.getBaseImage());
    }

    @Test
    void addValidAbstractImageWithSuccess() {
        AbstractImage abstractImage = builder.givenANotPersistedAbstractImage();

        CommandResponse commandResponse = abstractImageService.add(abstractImage.toJsonObject(urlApi));

        assertThat(commandResponse).isNotNull();
        assertThat(commandResponse.getStatus()).isEqualTo(200);
        AssertionsForClassTypes.assertThat(abstractImageService.find(commandResponse.getObject().getId())).isPresent();
        AbstractImage created = abstractImageService.find(commandResponse.getObject().getId()).get();
    }

    @Test
    void addValidAbstractImageWithBadNumFieldWidth() {
        AbstractImage abstractImage = builder.givenANotPersistedAbstractImage();
        abstractImage.setWidth(0);
        Assertions.assertThrows(
            WrongArgumentException.class, () -> {
                abstractImageService.add(abstractImage.toJsonObject(urlApi));
            }
        );
    }

    @Test
    void addValidAbstractImageWithBadNumFieldHeight() {
        AbstractImage abstractImage = builder.givenANotPersistedAbstractImage();
        abstractImage.setHeight(0);
        Assertions.assertThrows(
            WrongArgumentException.class, () -> {
                abstractImageService.add(abstractImage.toJsonObject(urlApi));
            }
        );
    }

    @Test
    void addValidAbstractImageWithBadNumFieldDepth() {
        AbstractImage abstractImage = builder.givenANotPersistedAbstractImage();
        abstractImage.setDepth(0);
        Assertions.assertThrows(
            WrongArgumentException.class, () -> {
                abstractImageService.add(abstractImage.toJsonObject(urlApi));
            }
        );
    }

    @Test
    void addValidAbstractImageWithBadNumFieldDuration() {
        AbstractImage abstractImage = builder.givenANotPersistedAbstractImage();
        abstractImage.setDuration(0);
        Assertions.assertThrows(
            WrongArgumentException.class, () -> {
                abstractImageService.add(abstractImage.toJsonObject(urlApi));
            }
        );
    }

    @Test
    void addValidAbstractImageWithBadNumFieldChannels() {
        AbstractImage abstractImage = builder.givenANotPersistedAbstractImage();
        abstractImage.setChannels(0);
        Assertions.assertThrows(
            WrongArgumentException.class, () -> {
                abstractImageService.add(abstractImage.toJsonObject(urlApi));
            }
        );
    }

    @Test
    void editAbstractImageWithSuccess() {
        AbstractImage abstractImage = builder.givenANotPersistedAbstractImage();
        abstractImage.setHeight(10000);
        abstractImage.setWidth(1000);
        abstractImage.setDuration(1);
        abstractImage.setOriginalFilename("OLDNAME");
        abstractImage = builder.persistAndReturn(abstractImage);

        JsonObject jsonObject = abstractImage.toJsonObject(urlApi);
        jsonObject.put("height", 90000);
        jsonObject.put("width", 9000);
        jsonObject.put("duration", 2);
        jsonObject.put("originalFilename", "NEWNAME");

        CommandResponse commandResponse = abstractImageService.edit(jsonObject, true);
        assertThat(commandResponse).isNotNull();
        assertThat(commandResponse.getStatus()).isEqualTo(200);
        AssertionsForClassTypes.assertThat(abstractImageService.find(commandResponse.getObject().getId())).isPresent();
        AbstractImage updated = abstractImageService.find(commandResponse.getObject().getId()).get();

        assertThat(updated.getHeight()).isEqualTo(90000);
        assertThat(updated.getWidth()).isEqualTo(9000);
        assertThat(updated.getDuration()).isEqualTo(2);
        assertThat(updated.getOriginalFilename()).isEqualTo("NEWNAME");
    }

    @Test
    void editAbstractImageMagnification() {
        ImageInstance imageInstance = builder.givenAnImageInstance();
        AbstractImage abstractImage = imageInstance.getBaseImage();

        assertThat(imageInstance.getPhysicalSizeX()).isEqualTo(abstractImage.getPhysicalSizeX());
        assertThat(imageInstance.getMagnification()).isEqualTo(abstractImage.getMagnification());

        JsonObject jsonObject = abstractImage.toJsonObject(urlApi);
        jsonObject.put("physicalSizeX", 2.5d);
        jsonObject.put("magnification", 20);

        CommandResponse commandResponse = abstractImageService.update(abstractImage, jsonObject);
        assertThat(commandResponse).isNotNull();
        assertThat(commandResponse.getStatus()).isEqualTo(200);
        AssertionsForClassTypes.assertThat(abstractImageService.find(commandResponse.getObject().getId())).isPresent();
        AbstractImage updated = abstractImageService.find(commandResponse.getObject().getId()).get();
        entityManager.refresh(abstractImage);

        assertThat(updated.getPhysicalSizeX()).isEqualTo(2.5);
        assertThat(updated.getMagnification()).isEqualTo(20);

        entityManager.refresh(imageInstance);

        assertThat(imageInstance.getPhysicalSizeX()).isEqualTo(2.5);
        assertThat(imageInstance.getMagnification()).isEqualTo(20);

        jsonObject = imageInstance.toJsonObject(urlApi);
        jsonObject.put("magnification", 40);

        commandResponse = imageInstanceService.update(imageInstance, jsonObject);
        assertThat(commandResponse).isNotNull();
        assertThat(commandResponse.getStatus()).isEqualTo(200);

        entityManager.refresh(imageInstance);

        assertThat(imageInstance.getPhysicalSizeX()).isEqualTo(2.5);
        assertThat(imageInstance.getMagnification()).isEqualTo(40);

        jsonObject = abstractImage.toJsonObject(urlApi);
        jsonObject.put("physicalSizeX", 6);
        jsonObject.put("magnification", 10);

        commandResponse = abstractImageService.update(abstractImage, jsonObject);
        assertThat(commandResponse).isNotNull();
        assertThat(commandResponse.getStatus()).isEqualTo(200);

        assertThat(abstractImage.getPhysicalSizeX()).isEqualTo(6);
        assertThat(abstractImage.getMagnification()).isEqualTo(10);
    }

    @Test
    void samplePerPixelIsUnknownWhenMissing() {
        AbstractImage abstractImage = builder.givenAnAbstractImage();
        abstractImage.setSamplePerPixel(null);

        assertThat(abstractImage.getApparentChannels()).isEmpty();

        ImageInstance imageInstance = builder.givenAnImageInstance(abstractImage, builder.givenAProject());
        JsonObject jsonObject = imageInstance.toJsonObject(urlApi);

        AssertionsForClassTypes.assertThat(jsonObject.get("samplePerPixel")).isNull();
        AssertionsForClassTypes.assertThat(jsonObject.get("extrinsicChannels")).isNull();
    }

    @Test
    void samplePerPixelColumnHasNoDefault() {
        String defaultValue = jdbcTemplate.queryForObject(
            "SELECT column_default FROM information_schema.columns "
                + "WHERE table_name = 'abstract_image' AND column_name = 'sample_per_pixel'",
            String.class
        );

        AssertionsForClassTypes.assertThat(defaultValue).isNull();
    }

    @Test
    void deleteAbstractImageWithSuccess() {
        AbstractImage abstractImage = builder.givenAnAbstractImage();

        CommandResponse commandResponse = abstractImageService.delete(abstractImage, null, null, true);

        assertThat(commandResponse).isNotNull();
        assertThat(commandResponse.getStatus()).isEqualTo(200);
        AssertionsForClassTypes.assertThat(abstractImageService.find(abstractImage.getId()).isEmpty());
    }

    @Test
    void deleteAbstractImageWithDependenciesWithSuccess() {
        AbstractImage abstractImage = builder.givenAnAbstractImage();

        AttachedFile attachedFile = builder.givenAnAttachedFile(abstractImage);

        assertThat(entityManager.find(AttachedFile.class, attachedFile.getId())).isNotNull();

        CommandResponse commandResponse = abstractImageService.delete(abstractImage, null, null, true);

        assertThat(commandResponse).isNotNull();
        assertThat(commandResponse.getStatus()).isEqualTo(200);

        assertThat(entityManager.find(AttachedFile.class, attachedFile.getId())).isNull();
    }

    @Test
    void deleteAbstractImageWithImageInProjectIsRefused() {
        AbstractImage abstractImage = builder.givenAnAbstractImage();
        ImageInstance imageInstance = builder.givenAnImageInstance(abstractImage, builder.givenAProject());
        Assertions.assertThrows(
            ForbiddenException.class, () -> {
                abstractImageService.delete(abstractImage, null, null, true);
            }
        );
    }

}
