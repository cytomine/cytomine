package org.cytomine.repository.persistence;

import java.util.List;
import java.util.UUID;

import org.cytomine.common.PostGisTestConfiguration;
import org.cytomine.common.repository.model.stat.payload.StatPerTermAndImage;
import org.cytomine.repository.RepositoryApp;
import org.cytomine.repository.mapper.StatsMapper;
import org.cytomine.repository.persistence.projection.StatPerTermAndImageProjection;
import org.cytomine.repository.persistence.projection.StatTermProjection;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

@SpringBootTest(classes = RepositoryApp.class)
@Import(PostGisTestConfiguration.class)
@Transactional
class TermRepositoryStatsTest {

    @Autowired
    TermRepository termRepository;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    private StatsMapper statsMapper;

    private long projectId;
    private long imageInstanceId;

    @BeforeEach
    void setUp() {
        long userId = jdbcTemplate.queryForObject(
            "INSERT INTO sec_user (version, username) VALUES (0, ?) RETURNING id", Long.class,
            UUID.randomUUID().toString());

        long abstractImageId = jdbcTemplate.queryForObject("SELECT nextval('hibernate_sequence')", Long.class);
        jdbcTemplate.update("INSERT INTO abstract_image (id, version) VALUES (?, 0)", abstractImageId);

        projectId = jdbcTemplate.queryForObject("SELECT nextval('hibernate_sequence')", Long.class);
        jdbcTemplate.update(
            "INSERT INTO project (id, version, are_images_downloadable, blind_mode, count_annotations, count_images,"
                + " count_job_annotations, count_reviewed_annotations, hide_admins_layers,"
                + " hide_users_layers, is_closed, mode, name) "
                + "VALUES (?, 0, false, false, 0, 0, 0, 0, false, false, false, 'CLASSIC', 'project')", projectId);

        imageInstanceId = jdbcTemplate.queryForObject("SELECT nextval('hibernate_sequence')", Long.class);
        jdbcTemplate.update("INSERT INTO image_instance (id, version, base_image_id, count_image_annotations,"
                + " count_image_job_annotations, count_image_reviewed_annotations, project_id, user_id, class) "
                + "VALUES (?, 0, ?, 0, 0, 0, ?, ?, 'be.cytomine.domain.image.ImageInstance')",
            imageInstanceId, abstractImageId, projectId, userId);

        // A user annotation without any term
        jdbcTemplate.update(
            "INSERT INTO user_annotation (id, version, count_comments, count_reviewed_annotations, image_id,"
                + " location, project_id, user_id, wkt_location) "
                + "VALUES (nextval('hibernate_sequence'), 0, 0, 0, ?,"
                + " ST_GeomFromText('POLYGON((0 0, 0 1, 1 1, 1 0, 0 0))'), ?, ?,"
                + " 'POLYGON((0 0, 0 1, 1 1, 1 0, 0 0))')",
            imageInstanceId, projectId, userId);
    }

    @Test
    void termStatsCountAnnotationsWithoutTermUnderNullId() {
        List<StatTermProjection> stats =
            termRepository.findAllByProjectForStats(projectId, null, null, Pageable.unpaged()).getContent();

        assertEquals(1, stats.size());
        assertNull(stats.getFirst().getId());
        assertEquals(1, stats.getFirst().getCount());
    }

    @Test
    void perTermAndImageStatsCountAnnotationsWithoutTermUnderNullTermId() {
        List<StatPerTermAndImageProjection> stats = termRepository
            .findAllPerTermAndImageByProjectForStats(projectId, null, null, Pageable.unpaged()).getContent();

        assertEquals(1, stats.size());
        assertEquals(imageInstanceId, stats.getFirst().getImageId());
        assertNull(stats.getFirst().getTermId());
        assertEquals(1, stats.getFirst().getCountAnnotations());
    
        StatPerTermAndImage payload = statsMapper.map(stats.getFirst());
        assertNull(payload.termId());
    }
}