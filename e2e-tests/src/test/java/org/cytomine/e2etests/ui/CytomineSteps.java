package org.cytomine.e2etests.ui;

import java.io.File;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import lombok.SneakyThrows;
import org.cytomine.e2etests.utils.ReportType;
import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.interactions.Actions;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.Select;
import org.openqa.selenium.support.ui.Wait;
import org.openqa.selenium.support.ui.WebDriverWait;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import static java.lang.String.format;
import static org.cytomine.e2etests.configuration.SeleniumDriver.DOWNLOAD_PATH;

@Component
public class CytomineSteps {

    @Autowired
    AnnotationTools annotationTools;

    @Autowired
    WebDriverUtils webDriverUtils;

    public void login(Wait<WebDriver> wait, URL cytomineUrl, String username, String password) {
        webDriverUtils.goTo(wait, cytomineUrl.toString());
        webDriverUtils.byIsDisplayed(wait, By.id("username"));
        webDriverUtils.bySendKeys(wait, By.id("username"), username);
        webDriverUtils.bySendKeys(wait, By.id("password"), password);
        webDriverUtils.byClick(wait, By.cssSelector("input[type='submit']"));
        webDriverUtils.byIsDisplayed(wait, By.id("app"));
    }

    public void logout(Wait<WebDriver> wait, URL cytomineUrl) {
        webDriverUtils.goTo(wait, cytomineUrl.toString());
        webDriverUtils.byClick(wait, By.cssSelector(".navbar-end .navbar-item.has-dropdown"));
        webDriverUtils.byClick(wait, By.cssSelector(".navbar-item .fa-power-off"));
        webDriverUtils.byIsDisplayed(wait, By.id("username"));
    }

    public void goToProjectTab(Wait<WebDriver> wait, String projectUrl, String tab) {
        webDriverUtils.goTo(wait, projectUrl);
        webDriverUtils.xpathClick(wait, "//nav[contains(@class, 'sidebar')]//a[normalize-space()='" + tab + "']");
    }

    public String createProject(Wait<WebDriver> wait, WebDriver driver, URL cytomineUrl, String projectName) {
        webDriverUtils.goTo(wait, cytomineUrl.toString());
        webDriverUtils.xpathClick(wait, "//a[@href='/projects']");
        webDriverUtils.clickButtonByText(wait, "New project");
        webDriverUtils.bySendKeys(wait, By.name("name"), projectName);
        webDriverUtils.clickButtonByText(wait, "Save");
        webDriverUtils.byIsDisplayed(wait, By.xpath("//h1[contains(text(), 'Project: ')]"));
        return driver.getCurrentUrl();
    }

    public void deleteProject(Wait<WebDriver> wait, String projectURL) {
        webDriverUtils.goTo(wait, projectURL);
        webDriverUtils.clickButtonByText(wait, "Delete");
        webDriverUtils.clickButtonByText(wait, "Confirm");
        webDriverUtils.byIsDisplayed(wait, By.xpath("//div[contains(text(), 'successfully deleted')]"));
    }

    public void listProjects(Wait<WebDriver> wait, URL cytomineUrl, Set<String> projectNames) {
        webDriverUtils.goTo(wait, cytomineUrl.toString());
        webDriverUtils.xpathClick(wait, "//a[@href='/projects']");
        webDriverUtils.byIsDisplayed(wait, By.xpath("//button[contains(text(), 'New project')]"));
        projectNames.forEach(
            name -> webDriverUtils.byIsDisplayed(wait, By.xpath(format("//a[contains(text(), '%s')]", name)))
        );
    }

    public void listImagesInProject(Wait<WebDriver> wait, String projectUrl, Set<String> imageNames) {
        webDriverUtils.goTo(wait, projectUrl.replace("configuration", "images"));
        imageNames.forEach(
            name -> webDriverUtils.byIsDisplayed(wait, By.xpath(format("//a[span[contains(text(), '%s')]]", name)))
        );
    }

    public void deleteOntology(Wait<WebDriver> wait, String ontologyURL) {
        webDriverUtils.goTo(wait, ontologyURL);
        webDriverUtils.clickButtonByText(wait, "Delete");
        webDriverUtils.clickButtonByText(wait, "Confirm");
        webDriverUtils.byIsDisplayed(wait, By.xpath("//div[contains(text(), 'successfully deleted')]"));
    }

    public void renameOntology(Wait<WebDriver> wait, String ontologyUrl, String newName) {
        webDriverUtils.goTo(wait, ontologyUrl);
        webDriverUtils.clickButtonByText(wait, "Rename");
        webDriverUtils.byClear(wait, By.name("name"));
        webDriverUtils.bySendKeys(wait, By.name("name"), newName);
        webDriverUtils.clickButtonByText(wait, "Save");
        webDriverUtils.byIsDisplayed(
            wait,
            By.xpath("//a[contains(@class, 'panel-block') and contains(., '" + newName + "')]")
        );
    }

    public void verifyOntologyName(Wait<WebDriver> wait, String ontologyUrl, String ontologyName) {
        webDriverUtils.goTo(wait, ontologyUrl);
        webDriverUtils.byIsDisplayed(
            wait,
            By.xpath("//a[contains(@class, 'panel-block') and contains(., '" + ontologyName + "')]")
        );
    }

    public void undoCommandFromHistory(Wait<WebDriver> wait, URL cytomineUrl, String operation, String description) {
        webDriverUtils.goTo(wait, cytomineUrl.toString() + "/history");
        String row = format("//tr[td[contains(., '%s')] and td//span[contains(., '%s')]]", description, operation);
        webDriverUtils.xpathClick(wait, row + "//button[contains(., 'Undo')]");
        webDriverUtils.byIsDisplayed(wait, By.xpath("//div[contains(text(), 'Action undone')]"));
        webDriverUtils.waitUntilByEmpty(wait, By.xpath("//div[contains(text(), 'Action undone')]"));
    }

    public String getOntologyUrlFromProject(Wait<WebDriver> wait, String projectURL) {
        webDriverUtils.goTo(wait, projectURL);
        webDriverUtils.xpathClick(wait, "//a[contains(@href, '/information')]");
        webDriverUtils.byIsDisplayed(wait, By.xpath("//td[contains(text(), 'Ontology')]"));
        return wait.until(d -> {
            var elements = d.findElements(By.xpath("//a[contains(@href, '/ontology/')]"));
            return elements.isEmpty() ? null : elements.getFirst().getAttribute("href");
        });
    }

    @SneakyThrows
    public void addImage(Wait<WebDriver> wait, URL cytomineUrl, String imageName, Optional<String> maybeProjectName) {
        uploadImageToStorage(wait, cytomineUrl, "cat.png", imageName, maybeProjectName);
        waitForUploadSuccess(wait, imageName);
        webDriverUtils.byIsDisplayed(wait, By.xpath("//button[contains(text(), 'Hide successful uploads')]"));
        webDriverUtils.clickButtonByText(wait, "Hide successful uploads");
    }

    @SneakyThrows
    public void addImageFromResource(
        Wait<WebDriver> wait,
        WebDriver driver,
        URL cytomineUrl,
        String resourcePath,
        String imageName,
        Optional<String> maybeProjectName
    ) {
        uploadImageToStorage(wait, cytomineUrl, resourcePath, imageName, maybeProjectName);
        // Some image formats need more time to be converted by PIMS
        Wait<WebDriver> conversionWait = new WebDriverWait(driver, Duration.ofSeconds(300));
        waitForUploadSuccess(conversionWait, imageName);
    }

    @SneakyThrows
    private void uploadImageToStorage(
        Wait<WebDriver> wait,
        URL cytomineUrl,
        String resourcePath,
        String imageName,
        Optional<String> maybeProjectName
    ) {
        webDriverUtils.goTo(wait, cytomineUrl.toString() + "/storage");
        webDriverUtils.byIsDisplayed(wait, By.xpath("//a[contains(., 'Add files')]"));

        Path tempDir = Files.createTempDirectory("selenium-upload");
        Path copiedFile = tempDir.resolve(imageName);
        try (var in = getClass().getClassLoader().getResourceAsStream(resourcePath)) {
            Files.copy(in, copiedFile);
        }
        maybeProjectName.ifPresent(projectName -> selectProject(wait, projectName));

        webDriverUtils.bySendKeysWait(wait, By.cssSelector("input[type='file']"), copiedFile.toString(), false);
        webDriverUtils.byIsDisplayed(wait, By.xpath("//button[contains(text(), 'Start upload') and not(@disabled)]"));
        webDriverUtils.clickButtonByText(wait, "Start upload");
        webDriverUtils.bySendKeys(
            wait,
            By.cssSelector("div.search-uploaded-file input[placeholder='Search']"),
            imageName
        );
        webDriverUtils.byIsDisplayed(
            wait,
            By.xpath("//div[contains(@class,'uploaded-files-list')]//*[contains(text(),'" + imageName + "')]")
        );
    }

    private void waitForUploadSuccess(Wait<WebDriver> wait, String imageName) {
        webDriverUtils.byIsDisplayed(
            wait,
            By.xpath(
                "//tr[.//td[@data-label='Filename']//span[normalize-space(.)='" + imageName + "']]"
                    + "//td[@data-label='Status']//span[@data-status='success']"
            )
        );
    }

    public void verifyImageThumbnail(Wait<WebDriver> wait, String projectUrl, String imageName) {
        webDriverUtils.goTo(wait, projectUrl.replace("configuration", "images"));
        By thumbnail = By.xpath(
            "//tr[.//span[contains(text(), '" + imageName + "')]]//img[contains(@class, 'image-thumbnail')]"
        );
        webDriverUtils.byIsDisplayed(wait, thumbnail);
        wait.until(d -> {
            try {
                WebElement image = d.findElement(thumbnail);
                Object loaded = ((JavascriptExecutor) d).executeScript(
                    "return arguments[0].complete && arguments[0].naturalWidth > 0;", image);
                return Boolean.TRUE.equals(loaded);
            } catch (Exception e) {
                return false;
            }
        });
    }

    public void verifyImageViewerCanvas(Wait<WebDriver> wait) {
        webDriverUtils.waitForCanvasReady(wait, By.cssSelector(".ol-viewport canvas"));
    }

    private void selectProject(Wait<WebDriver> wait, String projectName) {
        webDriverUtils.byClick(wait, By.cssSelector(".project-select .multiselect__tags"));

        By selectedOption = By.xpath(
            "//div[contains(@class,'project-select')]"
                + "//span[contains(@class,'multiselect__option--selected')]"
                + "/span[@data-option='" + projectName + "']"
        );
        if (webDriverUtils.isAbsent(wait, selectedOption)) {
            webDriverUtils.xpathClick(wait, "//span[@data-option='" + projectName + "']");
        } else {
            webDriverUtils.byClick(wait, By.cssSelector(".project-select .multiselect__select"));
        }

        webDriverUtils.waitUntilByEmpty(
            wait,
            By.xpath("//div[contains(@class,'project-select')]//input[@placeholder='Select options']")
        );
        webDriverUtils.byIsDisplayed(
            wait,
            By.xpath(
                "//div[contains(@class,'project-select')]"
                    + "//div[@class='multiselect__tags-wrap']"
                    + "[.//strong[normalize-space()='All'] or .//span[normalize-space()='" + projectName + "']]"
            )
        );
    }

    public void deleteImage(Wait<WebDriver> wait, URL cytomineUrl, String imageName) {
        webDriverUtils.goTo(wait, cytomineUrl.toString() + "/storage");
        webDriverUtils.waitLoading(wait);
        webDriverUtils.bySendKeys(
            wait,
            By.cssSelector("div.search-uploaded-file input[placeholder='Search']"),
            imageName
        );
        webDriverUtils.byIsDisplayed(
            wait,
            By.xpath("//div[contains(@class,'uploaded-files-list')]//span[@data-filename='" + imageName + "']")
        );
        webDriverUtils.byClick(
            wait,
            By.xpath("//div[contains(@class,'uploaded-files-list')]//button[@data-filename='" + imageName + "']")
        );
        webDriverUtils.clickButtonByText(wait, "Confirm");
        webDriverUtils.waitUntilByEmpty(
            wait,
            By.xpath("//div[contains(@class,'uploaded-files-list')]//span[@data-filename='" + imageName + "']")
        );
    }

    public void sortImagesInStorage(Wait<WebDriver> wait, URL cytomineUrl, Set<String> imageNames) {
        webDriverUtils.goTo(wait, cytomineUrl.toString() + "/storage");
        webDriverUtils.waitLoading(wait);

        for (String column : List.of("Filename", "Created", "Size", "Status")) {
            sortImagesByColumn(wait, column, true, imageNames);
            sortImagesByColumn(wait, column, false, imageNames);
        }
    }

    private void sortImagesByColumn(
        Wait<WebDriver> wait,
        String columnLabel,
        boolean descending,
        Set<String> imageNames
    ) {
        String header = "//div[contains(@class,'uploaded-files-list')]"
            + "//th[contains(@class,'is-sortable') and contains(normalize-space(.), '"
            + columnLabel
            + "')]";
        webDriverUtils.xpathClick(wait, header);
        String icon = descending
            ? "//span[contains(@class,'icon') and contains(@class,'is-desc')]"
            : "//span[contains(@class,'icon') and not(contains(@class,'is-desc'))"
                + " and not(contains(@class,'is-invisible'))]";
        webDriverUtils.byIsDisplayed(wait, By.xpath(header + "[contains(@class,'is-current-sort')]" + icon));

        webDriverUtils.waitUntilByEmpty(wait, By.cssSelector(".uploaded-files-list .message.is-danger"));
        imageNames.forEach(name -> webDriverUtils.byIsDisplayed(
            wait,
            By.xpath("//div[contains(@class,'uploaded-files-list')]//span[@data-filename='" + name + "']")
        ));
    }

    @SneakyThrows
    public String addTermToOntology(Wait<WebDriver> wait, WebDriver driver, String ontologyURL, String termName) {
        webDriverUtils.goTo(wait, ontologyURL);
        Thread.sleep(250);
        webDriverUtils.clickButtonByText(wait, "Add a term");
        webDriverUtils.bySendKeys(wait, By.name("name"), termName);
        webDriverUtils.clickButtonByText(wait, "Save");
        webDriverUtils.byIsDisplayed(
            wait,
            By.xpath("//span[contains(@class, 'ontology-term') and contains(text(), '" + termName + "')]")
        );
        return driver.getCurrentUrl();
    }

    public void deleteTermFromOntology(Wait<WebDriver> wait, String ontologyURL, String termName) {
        webDriverUtils.goTo(wait, ontologyURL);
        webDriverUtils.xpathClick(wait,
            "//span[contains(@class, 'ontology-term') and contains(text(), '" + termName + "')]");
        webDriverUtils.xpathClick(wait, "//button[contains(@data-delete-term, '" + termName + "')]");
        webDriverUtils.clickButtonByText(wait, "Confirm");
        webDriverUtils.waitUntilByEmpty(
            wait,
            By.xpath("//span[contains(@class, 'ontology-term') and contains(text(), '" + termName + "')]"));
    }

    public void makeTermChildOf(Wait<WebDriver> wait, WebDriver driver, String ontologyURL,
        String childTermName, String parentTermName) {
        webDriverUtils.goTo(wait, ontologyURL);
        webDriverUtils.waitLoading(wait);
        var source = wait.until(d -> d.findElement(By.xpath(
            "//span[contains(@class, 'ontology-term') and contains(text(), '" + childTermName + "')]")));
        var target = wait.until(d -> d.findElement(By.xpath(
            "//span[contains(@class, 'ontology-term') and contains(text(), '" + parentTermName + "')]")));
        new Actions(driver)
            .clickAndHold(source)
            .moveByOffset(1, 1)
            .moveToElement(target)
            .release()
            .perform();
        webDriverUtils.waitLoading(wait);
        webDriverUtils.byIsDisplayed(wait, By.xpath(
            "//span[contains(@class, 'ontology-term') and contains(text(), '" + childTermName + "')]"));
    }

    public void verifyTermsAbsentAfterRefresh(Wait<WebDriver> wait, String ontologyURL, String... termNames) {
        webDriverUtils.goTo(wait, ontologyURL);
        webDriverUtils.waitLoading(wait);
        for (String termName : termNames) {
            webDriverUtils.waitUntilByEmpty(
                wait,
                By.xpath("//span[contains(@class, 'ontology-term') and contains(text(), '" + termName + "')]")
            );
        }
    }

    public void openImageInViewer(Wait<WebDriver> wait, String projectURL) {
        webDriverUtils.goTo(wait, projectURL);
        webDriverUtils.xpathClick(wait, "//li//a[.//i[contains(@class, 'fa-image')]]");
        webDriverUtils.waitLoading(wait);
        webDriverUtils.byIsDisplayed(wait, By.xpath("//td//a[contains(@href, '/image/')]"));
        webDriverUtils.xpathClick(wait, "//td//a[contains(@href, '/image/')]");
        webDriverUtils.waitLoading(wait);
        webDriverUtils.byIsDisplayed(wait, By.cssSelector(".draw-tools-wrapper"));
    }

    public void selectTermForAnnotation(Wait<WebDriver> wait, String termName) {
        webDriverUtils.xpathClick(wait, "//div[contains(@class, 'term-selection')]//button");
        webDriverUtils.byIsDisplayed(wait, By.cssSelector(".ontology-tree-container"));
        webDriverUtils.xpathClick(wait,
            "//div[contains(@class, 'ontology-tree-container')]//div[contains(@class, "
                + "'tree-selector')]"
                +
                "[.//span[contains(@class, 'ontology-term') and contains(text(), '" + termName
                + "')]]");
        webDriverUtils.byIsDisplayed(wait, By.cssSelector(".term-selection .color-preview"));
        webDriverUtils.xpathClick(wait, "//div[contains(@class, 'term-selection')]//button");
    }

    public void verifyAnnotationCreated(Wait<WebDriver> wait) {
        webDriverUtils.byIsDisplayed(wait, By.cssSelector(".draw-tools-wrapper"));
        webDriverUtils.xpathClick(wait, "//button[.//i[contains(@class, 'fa-mouse-pointer')]]");
        webDriverUtils.byIsDisplayed(wait, By.xpath(
            "//button[contains(@class, 'is-selected') and .//i[contains(@class, "
                + "'fa-mouse-pointer')]]"));
    }

    public void verifyAnnotationProcessedWithSam(Wait<WebDriver> wait) {
        verifyAnnotationCreated(wait);
        webDriverUtils.byIsDisplayed(wait, By.xpath("//*[contains(text(),'Successful SAM Processing !')]"));
    }

    public void createAnnotationAndSearchAnnotations(Wait<WebDriver> wait, WebDriver driver, int nbAnnotations) {
        annotationTools.drawRectangleAnnotation(wait, driver);
        webDriverUtils.clickButtonByText(wait, "Search for similar annotations");
        webDriverUtils.byIsDisplayed(wait, By.xpath("//*[contains(text(), 'Similar annotations')]"));
        By annotationsSelector = By.cssSelector(".similar-annotations-playground .annotation-data");
        wait.until(d -> d.findElements(annotationsSelector).size() == nbAnnotations);
    }

    @SneakyThrows
    public void uploadTask(Wait<WebDriver> wait, URL cytomineUrl, String zipName) {
        webDriverUtils.goTo(wait, cytomineUrl.toString() + "/apps");
        webDriverUtils.byIsDisplayed(wait, By.cssSelector(".upload-icon"));
        String bundleName = "selenium-" + UUID.randomUUID() + ".zip";
        Path tempDir = Files.createTempDirectory("selenium-task");
        Path copiedFile = tempDir.resolve(bundleName);
        try (var in = getClass().getClassLoader().getResourceAsStream(zipName)) {
            Files.copy(in, copiedFile);
        }

        webDriverUtils.bySendKeysWait(wait, By.cssSelector("input[type='file']"), copiedFile.toString(), false);
        webDriverUtils.clickButtonByText(wait, "Upload");
        webDriverUtils.byIsDisplayed(wait, By.xpath("//*[contains(text(),'Upload completed')]"));
    }

    public void deleteTask(Wait<WebDriver> wait, URL cytomineUrl, String taskName) {
        webDriverUtils.goTo(wait, cytomineUrl.toString() + "/apps");
        webDriverUtils.byIsDisplayed(
            wait,
            By.xpath("//p[contains(@class, 'title') and contains(text(), '" + taskName + "')]")
        );
        webDriverUtils.xpathClick(
            wait,
            "//div[contains(@class, 'card') and .//p[contains(@class, 'title') and contains(text(), '" + taskName
                + "')]]//a[contains(text(), 'More')]"
        );

        webDriverUtils.byIsDisplayed(wait, By.cssSelector(".panel-heading .panel-actions"));
        webDriverUtils.byClick(wait, By.cssSelector(".panel-actions .dropdown .icon"));

        webDriverUtils.xpathClick(
            wait,
            "//a[contains(@class, 'dropdown-item') and .//span[contains(text(), 'Delete')]]"
        );
        webDriverUtils.clickButtonByText(wait, "Confirm");
        webDriverUtils.byIsDisplayed(wait, By.xpath("//div[contains(text(), 'App deleted successfully')]"));
    }

    public void selectTask(Wait<WebDriver> wait, String taskName, String taskVersion) {
        By appButton = By.xpath("//button[contains(@class,'button')][.//i[contains(@class,'fa-chevron-up')]]");
        webDriverUtils.byClick(wait, appButton);

        String optionXpath = format(
            "//option[contains(text(), '%s') and contains(text(), '%s')]",
            taskName,
            taskVersion
        );
        webDriverUtils.xpathClick(wait, optionXpath);
        webDriverUtils.byIsDisplayed(
            wait,
            By.xpath(format(
                "//div[contains(@class,'selected-app-card')]//strong[contains(text(),'%s') and contains(text(),'%s')]",
                taskName,
                taskVersion
            ))
        );
    }

    public void selectAnnotationForGeometryInput(Wait<WebDriver> wait) {
        webDriverUtils.clickButtonByText(wait, "Select");
        webDriverUtils.byIsDisplayed(wait, By.cssSelector(".modal-card .annotation-content"));
        wait.until(d -> !d.findElements(By.cssSelector(".annotation-content > div")).isEmpty());

        webDriverUtils.byClick(wait, By.cssSelector(".annotation-content > div:first-child"));
        webDriverUtils.byIsDisplayed(wait, By.cssSelector(".annotation-content > div.selected"));

        webDriverUtils.byIsDisplayed(wait, By.cssSelector(".modal-card .modal-card-foot .is-link"));
        webDriverUtils.byClick(wait, By.cssSelector(".modal-card .modal-card-foot .is-link"));

        webDriverUtils.byIsDisplayed(
            wait,
            By.xpath("//div[contains(@class, 'annotation-container') and contains(text(), 'Annotation')]")
        );
    }

    public void runTask(Wait<WebDriver> wait, WebDriver driver) {
        webDriverUtils.clickButtonByText(wait, "Run Task");
        Wait<WebDriver> longWait = new WebDriverWait(driver, Duration.ofSeconds(300));
        webDriverUtils.byIsDisplayed(longWait, By.cssSelector(".is-success .fa-check-circle"));
    }

    public void verifyTaskRunActivity(Wait<WebDriver> wait, String projectUrl) {
        webDriverUtils.goTo(wait, projectUrl.replace("configuration", "apps"));
        webDriverUtils.byClick(wait, By.cssSelector("table tbody tr:first-child button.is-info"));
        webDriverUtils.byIsDisplayed(
            wait,
            By.xpath("//ul[contains(@class,'activity-list')]"
                + "//span[contains(@class,'activity-message') and normalize-space(text())='Run finished']")
        );
        webDriverUtils.byIsDisplayed(wait, By.xpath("//h2[normalize-space(text())='App output']"));
    }

    public void deleteTaskRun(Wait<WebDriver> wait, String projectUrl, String taskName) {
        webDriverUtils.goTo(wait, projectUrl.replace("configuration", "apps"));
        webDriverUtils.byClick(wait, By.cssSelector("table tbody tr:first-child button.is-danger"));
        webDriverUtils.clickButtonByText(wait, "Confirm");
        webDriverUtils.waitUntilByEmpty(wait, By.xpath("//*[contains(text(),'" + taskName + "')]"));
    }

    public void addUserToProject(Wait<WebDriver> wait, String projectUrl, String username) {
        webDriverUtils.goTo(wait, projectUrl);
        webDriverUtils.byClick(wait, By.xpath("//label[contains(@class,'b-radio') and contains(text(),'Members')]"));
        webDriverUtils.clickButtonByText(wait, "Add members");
        By searchInput = By.xpath("//input[@placeholder='Search user...']");
        webDriverUtils.byClick(wait, searchInput);
        webDriverUtils.bySendKeys(wait, searchInput, username);
        webDriverUtils.byClick(
            wait,
            By.xpath("//a[contains(@class,'dropdown-item') and contains(.,'" + username + "')]")
        );
        webDriverUtils.byClick(
            wait,
            By.xpath(
                "//button[contains(@class,'button') "
                    + "and contains(@class,'is-link') "
                    + "and normalize-space(text())='Add']"
            )
        );
        webDriverUtils.byIsDisplayed(wait, By.xpath("//*[contains(text(),'" + username + "')]"));
    }

    public void changeUserRole(Wait<WebDriver> wait, String projectUrl, String username) {
        webDriverUtils.goTo(wait, projectUrl);
        webDriverUtils.byClick(wait, By.xpath("//label[contains(@class,'b-radio') and contains(text(),'Members')]"));
        String roleIcon = "//td[@data-label='Username' and normalize-space(text())='" + username + "']"
            + "/following-sibling::td[@data-label='Role']//i[contains(@class,'fa-user-cog')]";
        webDriverUtils.byClick(wait, By.xpath(roleIcon));
        webDriverUtils.byIsDisplayed(
            wait,
            By.xpath(roleIcon + "[not(contains(@class,'disabled'))]")
        );
    }

    public void removeUserFromProject(Wait<WebDriver> wait, String projectUrl, String username) {
        webDriverUtils.goTo(wait, projectUrl);
        webDriverUtils.byClick(wait, By.xpath("//label[contains(@class,'b-radio') and contains(text(),'Members')]"));
        webDriverUtils.byClick(
            wait,
            By.xpath("//td[@data-label='Username' and normalize-space(text())='" + username + "']"
                + "/preceding-sibling::td[contains(@class,'checkbox-cell')]//label[contains(@class,'b-checkbox')]")
        );
        webDriverUtils.clickButtonByText(wait, "Remove selected members");
        webDriverUtils.clickButtonByText(wait, "Confirm");
        webDriverUtils.waitUntilByEmpty(wait, By.xpath("//*[contains(text(),'" + username + "')]"));
    }

    public void filterProjectByName(
        Wait<WebDriver> wait,
        URL cytomineUrl,
        String projectNameToSearch,
        List<String> projectNames
    ) {
        webDriverUtils.goTo(wait, cytomineUrl.toString() + "/projects");
        By searchInput = By.cssSelector("div.search-projects input[type='search']");
        webDriverUtils.byClick(wait, searchInput);
        webDriverUtils.bySendKeys(wait, searchInput, projectNameToSearch);

        projectNames.forEach(projectName ->
            webDriverUtils.waitUntilByEmpty(
                wait,
                By.xpath("//a[normalize-space(text())='" + projectName + "']")
            )
        );
        webDriverUtils.byIsDisplayed(wait, By.xpath("//a[normalize-space(text())='" + projectNameToSearch + "']"));
        webDriverUtils.byClear(wait, searchInput);
    }

    public void filterAnnotationsByTerm(Wait<WebDriver> wait, String projectUrl, String termName) {
        webDriverUtils.goTo(wait, projectUrl.replace("configuration", "annotations"));

        By termsMultiselect = By.xpath(
            "//div[contains(@class,'filter')]"
                + "[.//div[contains(@class,'filter-label') and normalize-space()='Terms']]"
                + "/div[contains(@class,'filter-body')]"
                + "//div[contains(@class,'multiselect__select')]"
        );
        webDriverUtils.byClick(wait, termsMultiselect);

        By selectAll = By.xpath(
            "//div[contains(@class,'filter')]"
                + "[.//div[contains(@class,'filter-label') and normalize-space()='Terms']]"
                + "//li[contains(@class,'multiselect__select-all')]"
        );
        webDriverUtils.byClick(wait, selectAll);

        By testTerm = By.xpath(
            "//span[contains(@class,'ontology-term') and normalize-space()='" + termName + "']"
        );
        webDriverUtils.byClick(wait, testTerm);

        webDriverUtils.byIsDisplayed(
            wait,
            By.xpath("//h2[span[normalize-space(text())='" + termName + "'] and contains(., '(1)')]")
        );
        webDriverUtils.waitUntilByEmpty(wait, By.xpath("//div[contains(text(), 'NO TERM')]"));
        webDriverUtils.waitUntilByEmpty(wait, By.xpath("//div[contains(text(), 'MULTIPLE TERMS')]"));
    }

    public void downloadAnnotationReport(
        Wait<WebDriver> wait,
        String projectUrl,
        String projectName,
        ReportType format
    ) {
        webDriverUtils.goTo(wait, projectUrl.replace("configuration", "annotations"));
        webDriverUtils.clickButtonByText(wait, "Download " + format);

        String filenameSuffix = "_" + projectName + "_annotations." + format.getLabel();
        Instant end = Instant.now().plus(Duration.ofSeconds(5));

        while (Instant.now().isBefore(end)) {
            File directory = new File(DOWNLOAD_PATH);
            File[] matches = directory.listFiles((d, name) -> name.endsWith(filenameSuffix));
            if (matches != null && matches.length > 0 && matches[0].length() > 0) {
                return;
            }
            try {
                Thread.sleep(500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        throw new RuntimeException("File ending with " + filenameSuffix + " was not found!");
    }

    public void exportAnnotations(Wait<WebDriver> wait, String projectUrl, String projectName) {
        webDriverUtils.goTo(wait, projectUrl.replace("configuration", "annotations"));
        webDriverUtils.clickButtonByText(wait, "Export annotations");

        String filenameSuffix = "_" + projectName + "_annotations.zip";
        Instant end = Instant.now().plus(Duration.ofSeconds(5));

        while (Instant.now().isBefore(end)) {
            File directory = new File(DOWNLOAD_PATH);
            File[] matches = directory.listFiles((d, name) -> name.endsWith(filenameSuffix));
            if (matches != null && matches.length > 0 && matches[0].length() > 0) {
                return;
            }
            try {
                Thread.sleep(500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        throw new RuntimeException("File ending with " + filenameSuffix + " was not found!");
    }

    public void exportOntology(Wait<WebDriver> wait, String ontologyUrl, String ontologyName) {
        webDriverUtils.goTo(wait, ontologyUrl);
        webDriverUtils.clickButtonByText(wait, "Export ontology");

        String filename = ontologyName + "." + ReportType.JSON.getLabel();
        Instant end = Instant.now().plus(Duration.ofSeconds(5));

        while (Instant.now().isBefore(end)) {
            File directory = new File(DOWNLOAD_PATH);
            File[] matches = directory.listFiles((d, name) -> name.equals(filename));
            if (matches != null && matches.length > 0 && matches[0].length() > 0) {
                return;
            }
            try {
                Thread.sleep(500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        throw new RuntimeException("Ontology with name " + filename + " was not found!");
    }

    public void createUser(
        Wait<WebDriver> wait,
        URL cytomineUrl,
        String username,
        String firstname,
        String lastname,
        String email,
        String password
    ) {
        createUser(wait, cytomineUrl, username, firstname, lastname, email, password, null);
    }

    public void createUser(
        Wait<WebDriver> wait,
        URL cytomineUrl,
        String username,
        String firstname,
        String lastname,
        String email,
        String password,
        String role
    ) {
        webDriverUtils.goTo(wait, cytomineUrl.toString() + "/admin?tab=users");
        webDriverUtils.byIsDisplayed(wait, By.xpath("//button[contains(text(), 'New user')]"));
        webDriverUtils.clickButtonByText(wait, "New user");
        webDriverUtils.byIsDisplayed(wait, By.name("username"));
        webDriverUtils.bySendKeys(wait, By.name("username"), username);
        webDriverUtils.bySendKeys(wait, By.name("firstname"), firstname);
        webDriverUtils.bySendKeys(wait, By.name("lastname"), lastname);
        webDriverUtils.bySendKeys(wait, By.name("email"), email);
        webDriverUtils.bySendKeys(wait, By.name("password"), password);
        if (role != null) {
            selectUserRole(wait, role);
        }
        webDriverUtils.clickButtonByText(wait, "Save");
        webDriverUtils.bySendKeys(wait, By.cssSelector(".content-wrapper input[type='search']"), lastname);
        webDriverUtils.byIsDisplayed(wait, By.xpath("//td[normalize-space(text())='" + username + "']"));
    }

    private void selectUserRole(Wait<WebDriver> wait, String role) {
        By roleSelect = By.xpath(
            "//div[contains(@class,'field') and contains(@class,'is-horizontal')]"
                + "[.//label[normalize-space()='Role']]//select"
        );
        wait.until(d -> {
            new Select(d.findElement(roleSelect)).selectByVisibleText(role);
            return true;
        });
        if ("Admin".equals(role)) {
            webDriverUtils.byClick(
                wait,
                By.xpath("//label[contains(@class,'b-checkbox')]"
                    + "[contains(.,'I confirm that I want to make this user an admin')]")
            );
        }
    }

    public void editUser(
        Wait<WebDriver> wait,
        URL cytomineUrl,
        String username,
        String lastname,
        String newFirstname,
        String newLastname
    ) {
        webDriverUtils.goTo(wait, cytomineUrl.toString() + "/admin?tab=users");
        webDriverUtils.byIsDisplayed(wait, By.xpath("//button[contains(text(), 'New user')]"));
        webDriverUtils.bySendKeys(wait, By.cssSelector(".content-wrapper input[type='search']"), lastname);
        webDriverUtils.xpathClick(
            wait,
            "//tr[.//td[normalize-space(text())='" + username + "']]//button[contains(text(), 'Edit')]"
        );
        webDriverUtils.byIsDisplayed(wait, By.name("firstname"));
        webDriverUtils.byClear(wait, By.name("firstname"));
        webDriverUtils.bySendKeys(wait, By.name("firstname"), newFirstname);
        webDriverUtils.byClear(wait, By.name("lastname"));
        webDriverUtils.bySendKeys(wait, By.name("lastname"), newLastname);
        webDriverUtils.clickButtonByText(wait, "Save");
        wait.until(ExpectedConditions.invisibilityOfElementLocated(By.name("firstname")));
    }

    public void verifyConnectAsVisible(
        Wait<WebDriver> wait,
        URL cytomineUrl,
        String username,
        String lastname,
        boolean expected
    ) {
        goToAdminUsers(wait, cytomineUrl, lastname);
        webDriverUtils.byIsDisplayed(wait, By.xpath("//td[normalize-space(text())='" + username + "']"));
        By connectAs = By.cssSelector("button[data-testid='connect-as-" + username + "']");
        if (expected) {
            webDriverUtils.byIsDisplayed(wait, connectAs);
        } else {
            webDriverUtils.waitUntilByEmpty(wait, connectAs);
        }
    }

    public void connectAs(Wait<WebDriver> wait, URL cytomineUrl, String username, String lastname) {
        goToAdminUsers(wait, cytomineUrl, lastname);
        webDriverUtils.byClick(wait, By.cssSelector("button[data-testid='connect-as-" + username + "']"));
        webDriverUtils.byIsDisplayed(wait, By.cssSelector(".modal-card-foot button.is-warning"));
        webDriverUtils.byClick(wait, By.cssSelector(".modal-card-foot button.is-warning"));
        verifyActingAs(wait, username);
    }

    public void verifyActingAs(Wait<WebDriver> wait, String username) {
        By banner = By.cssSelector("[data-testid='acting-as-banner']");
        webDriverUtils.byIsDisplayed(wait, banner);
        wait.until(d -> d.findElement(banner).getText().contains(username));
        webDriverUtils.byIsDisplayed(wait, By.cssSelector("[data-testid='acting-as-exit']"));
    }

    public void verifyAdminMenuVisible(Wait<WebDriver> wait, boolean expected) {
        By adminMenu = By.cssSelector("[data-testid='admin-menu']");
        if (expected) {
            webDriverUtils.byIsDisplayed(wait, adminMenu);
        } else {
            webDriverUtils.waitUntilByEmpty(wait, adminMenu);
        }
    }

    public void exitActingAs(Wait<WebDriver> wait) {
        webDriverUtils.byClick(wait, By.cssSelector("[data-testid='acting-as-exit']"));
        webDriverUtils.waitUntilByEmpty(wait, By.cssSelector("[data-testid='acting-as-banner']"));
    }

    public void exitActingAsIfNeeded(Wait<WebDriver> wait) {
        if (!wait.until(d -> d.findElements(By.cssSelector("[data-testid='acting-as-exit']"))).isEmpty()) {
            exitActingAs(wait);
        }
    }

    private void goToAdminUsers(Wait<WebDriver> wait, URL cytomineUrl, String search) {
        webDriverUtils.goTo(wait, cytomineUrl.toString() + "/admin?tab=users");
        By searchInput = By.cssSelector(".content-wrapper input[type='search']");
        webDriverUtils.byIsDisplayed(wait, searchInput);
        webDriverUtils.byClear(wait, searchInput);
        webDriverUtils.bySendKeys(wait, searchInput, search);
        webDriverUtils.byIsDisplayed(wait, By.xpath("//button[contains(text(), 'New user')]"));
    }

    public void deleteUser(
        Wait<WebDriver> wait,
        URL cytomineUrl,
        String username,
        String lastname
    ) {
        webDriverUtils.goTo(wait, cytomineUrl.toString() + "/admin?tab=users");
        webDriverUtils.byIsDisplayed(wait, By.xpath("//button[contains(text(), 'New user')]"));
        webDriverUtils.bySendKeys(wait, By.cssSelector(".content-wrapper input[type='search']"), lastname);
        webDriverUtils.xpathClick(
            wait,
            "//tr[.//td[normalize-space(text())='" + username + "']]//button[contains(text(), 'Delete')]"
        );
        webDriverUtils.xpathClick(
            wait,
            "//div[contains(@class, 'modal')]//footer//button[contains(@class, 'is-danger') "
                + "and contains(text(), 'Delete')]"
        );
        webDriverUtils.byIsDisplayed(wait, By.xpath("//div[contains(text(), 'User successfully deleted')]"));
        wait.until(ExpectedConditions.invisibilityOfElementLocated(
            By.xpath("//td[contains(normalize-space(text()), '" + username + "')]")
        ));
    }

    public void createTag(Wait<WebDriver> wait, URL cytomineUrl, String tagName) {
        goToAdminTags(wait, cytomineUrl);
        webDriverUtils.clickButtonByText(wait, "New tag");
        webDriverUtils.byIsDisplayed(wait, By.name("name"));
        webDriverUtils.bySendKeys(wait, By.name("name"), tagName);
        webDriverUtils.clickButtonByText(wait, "Save");
        webDriverUtils.byIsDisplayed(wait, By.xpath("//div[contains(text(), 'successfully created')]"));
        webDriverUtils.byIsDisplayed(wait, tagRow(tagName));
    }

    public void editTag(Wait<WebDriver> wait, URL cytomineUrl, String tagName, String newTagName) {
        goToAdminTags(wait, cytomineUrl);
        webDriverUtils.xpathClick(wait, tagRowXpath(tagName) + "//button[contains(text(), 'Edit')]");
        webDriverUtils.byIsDisplayed(wait, By.name("name"));
        webDriverUtils.byClear(wait, By.name("name"));
        webDriverUtils.bySendKeys(wait, By.name("name"), newTagName);
        webDriverUtils.clickButtonByText(wait, "Save");
        webDriverUtils.byIsDisplayed(wait, By.xpath("//div[contains(text(), 'successfully updated')]"));
        webDriverUtils.byIsDisplayed(wait, tagRow(newTagName));
        webDriverUtils.waitUntilByEmpty(wait, tagRow(tagName));
    }

    public void deleteTag(Wait<WebDriver> wait, URL cytomineUrl, String tagName) {
        goToAdminTags(wait, cytomineUrl);
        webDriverUtils.xpathClick(wait, tagRowXpath(tagName) + "//button[contains(text(), 'Delete')]");
        webDriverUtils.clickButtonByText(wait, "Confirm");
        webDriverUtils.byIsDisplayed(wait, By.xpath("//div[contains(text(), 'successfully deleted')]"));
        webDriverUtils.waitUntilByEmpty(wait, tagRow(tagName));
    }

    public void sortTags(Wait<WebDriver> wait, URL cytomineUrl, String firstCreatedTag, String secondCreatedTag) {
        goToAdminTags(wait, cytomineUrl);

        for (String column : List.of("Name", "Created")) {
            sortTagsByColumn(wait, column, false, firstCreatedTag, secondCreatedTag);
            sortTagsByColumn(wait, column, true, secondCreatedTag, firstCreatedTag);
        }
    }

    private void sortTagsByColumn(
        Wait<WebDriver> wait,
        String columnLabel,
        boolean descending,
        String expectedBefore,
        String expectedAfter
    ) {
        String header = "//th[contains(@class,'is-sortable') and contains(normalize-space(.), '"
            + columnLabel
            + "')]";
        webDriverUtils.xpathClick(wait, header);
        String icon = descending
            ? "//span[contains(@class,'icon') and contains(@class,'is-desc')]"
            : "//span[contains(@class,'icon') and not(contains(@class,'is-desc'))"
                + " and not(contains(@class,'is-invisible'))]";
        webDriverUtils.byIsDisplayed(wait, By.xpath(header + "[contains(@class,'is-current-sort')]" + icon));

        verifyTagsRelativeOrder(wait, expectedBefore, expectedAfter);
    }

    private void verifyTagsRelativeOrder(Wait<WebDriver> wait, String expectedBefore, String expectedAfter) {
        webDriverUtils.waitLoading(wait);
        wait.until(d -> {
            List<String> names = d.findElements(By.xpath("//td[@data-label='Name']")).stream()
                .map(element -> element.getText().trim())
                .toList();
            int before = names.indexOf(expectedBefore);
            int after = names.indexOf(expectedAfter);
            return before >= 0 && after >= 0 && before < after;
        });
    }

    public void changeTagsPerPage(Wait<WebDriver> wait, URL cytomineUrl, int perPage, String... expectedTagNames) {
        goToAdminTags(wait, cytomineUrl);
        By perPageSelect = By.cssSelector(".level-left select");
        webDriverUtils.byIsDisplayed(wait, perPageSelect);
        wait.until(d -> {
            try {
                new Select(d.findElement(perPageSelect)).selectByVisibleText(perPage + " per page");
                return true;
            } catch (Exception e) {
                return false;
            }
        });
        wait.until(d -> d.findElements(By.xpath("//td[@data-label='Name']")).size() <= perPage);
        for (String tagName : expectedTagNames) {
            webDriverUtils.byIsDisplayed(wait, tagRow(tagName));
        }
    }

    private void goToAdminTags(Wait<WebDriver> wait, URL cytomineUrl) {
        webDriverUtils.goTo(wait, cytomineUrl.toString() + "/admin?tab=tags");
        webDriverUtils.byIsDisplayed(wait, By.xpath("//button[contains(text(), 'New tag')]"));
    }

    private By tagRow(String tagName) {
        return By.xpath(tagRowXpath(tagName));
    }

    private String tagRowXpath(String tagName) {
        return "//tr[td[@data-label='Name' and normalize-space(text())='" + tagName + "']]";
    }

    public void checkRecentlyViewedProjects(
        Wait<WebDriver> wait,
        URL cytomineUrl,
        String projectName,
        String imageName
    ) {
        webDriverUtils.goTo(wait, cytomineUrl.toString());
        webDriverUtils.byIsDisplayed(wait, By.xpath("//div[contains(text(), " + projectName + ")]"));
        webDriverUtils.byIsDisplayed(wait, By.xpath("//div[contains(text(), " + imageName + ")]"));
        webDriverUtils.waitUntilByEmpty(wait, By.xpath("//div[contains(text(), 'No project recently opened')]"));
    }

    public void checkPimsImportProject(
        Wait<WebDriver> wait,
        URL cytomineUrl,
        String projectName,
        String imageName
    ) {
        webDriverUtils.goTo(wait, cytomineUrl.toString() + "/projects");
        webDriverUtils.byIsDisplayed(wait, By.xpath("//div[contains(text(), " + projectName + ")]"));
        webDriverUtils.xpathClick(wait, "//a[contains(text(), '" + projectName + "')]");
        webDriverUtils.byIsDisplayed(wait, By.xpath("//div[contains(text(), " + imageName + ")]"));
    }

    public void reviewAnnotations(Wait<WebDriver> wait) {
        By validateButton = By.xpath(
            "//div[contains(@class,'buttons') and contains(@class,'has-addons')]"
                + "//button[contains(@class,'is-success')][.//i[contains(@class,'fa-check')]]"
        );
        By rejectButton = By.xpath(
            "//div[contains(@class,'buttons') and contains(@class,'has-addons')]"
                + "//button[@disabled][.//i[contains(@class,'fa-minus')]]"
        );
        webDriverUtils.waitUntilByEmpty(wait, validateButton);
        webDriverUtils.waitUntilByEmpty(wait, rejectButton);

        webDriverUtils.byClick(wait, By.cssSelector(".fa-check-circle"));
        webDriverUtils.byIsDisplayed(
            wait,
            By.xpath("//a[contains(@class,'active')][.//i[contains(@class,'fa-check-circle')]]")
        );

        webDriverUtils.clickButtonByText(wait, "Start review");
        webDriverUtils.byIsDisplayed(wait, validateButton);
        webDriverUtils.byIsDisplayed(wait, rejectButton);

        webDriverUtils.clickButtonByText(wait, "Accept all");
        webDriverUtils.clickButtonByText(wait, "Reject all");
        webDriverUtils.clickButtonByText(wait, "Continue my review later");
        webDriverUtils.clickButtonByText(wait, "Continue review");

        webDriverUtils.clickButtonByText(wait, "Cancel my review");

        webDriverUtils.clickButtonByText(wait, "Start review");
        webDriverUtils.clickButtonByText(wait, "Validate my review");

        webDriverUtils.clickButtonByText(wait, "Unvalidate and continue my review");
    }

    public void createImageGroup(
        Wait<WebDriver> wait,
        String projectUrl,
        String imageGroupName,
        Set<String> imageNames
    ) {
        webDriverUtils.goTo(wait, projectUrl.replace("configuration", "image-groups"));
        webDriverUtils.clickButtonByText(wait, "Add image group");
        webDriverUtils.bySendKeys(wait, By.cssSelector("input[name='name']"), imageGroupName);
        webDriverUtils.clickButtonByText(wait, "Save");
        webDriverUtils.byIsDisplayed(wait, By.xpath("//div[contains(text(), 'Image group successfully created')]"));
        webDriverUtils.waitUntilByEmpty(wait, By.xpath("//div[contains(text(), 'Image group successfully created')]"));

        for (String imageName : imageNames) {
            webDriverUtils.xpathClick(
                wait,
                "//tr[td[normalize-space()='" + imageName + "']]//button[normalize-space()='Add']"
            );
        }

        webDriverUtils.clickButtonByText(wait, "Close");
    }

    public void deleteImageGroup(
        Wait<WebDriver> wait,
        String projectUrl,
        String imageGroupName
    ) {
        webDriverUtils.goTo(wait, projectUrl.replace("configuration", "image-groups"));
        webDriverUtils.xpathClick(
            wait,
            "//tr[td//a[normalize-space()='" + imageGroupName + "']]"
                + "//td[contains(@class,'chevron-cell')]//a[@role='button']"
        );
        webDriverUtils.clickButtonByText(wait, "Delete");
        webDriverUtils.clickButtonByText(wait, "Confirm");

        webDriverUtils.byIsDisplayed(
            wait,
            By.xpath("//div[contains(text(), 'Image group " + imageGroupName + " was successfully deleted')]")
        );
        webDriverUtils.waitUntilByEmpty(
            wait,
            By.xpath("//div[contains(text(), 'Image group " + imageGroupName + " was successfully deleted')]")
        );
    }

    public void openImageGroupInViewer(
        Wait<WebDriver> wait,
        String projectUrl,
        String imageGroupName
    ) {
        webDriverUtils.goTo(wait, projectUrl.replace("configuration", "image-groups"));
        webDriverUtils.xpathClick(wait, "//a[normalize-space()='" + imageGroupName + "']");
        webDriverUtils.waitLoading(wait);
        webDriverUtils.byIsDisplayed(wait, By.cssSelector(".draw-tools-wrapper"));
    }

    public void linkAnnotationToOtherView(Wait<WebDriver> wait) {
        String cell = "(//div[contains(@class, 'map-cell')])[1]";

        webDriverUtils.byIsDisplayed(wait, By.xpath(cell + "//div[contains(@class, 'annotation-details-container')]"));

        webDriverUtils.xpathClick(
            wait,
            cell + "//button[.//i[contains(@class, 'fa-link')] and not(.//i[contains(@class, 'fa-paste')])]"
        );

        String linkableView = cell + "//div[contains(@class, 'special-paste-container')]"
            + "//a[contains(@class, 'panel-block') and not(contains(@class, 'is-disabled'))]";
        webDriverUtils.byIsDisplayed(wait, By.xpath(linkableView));
        webDriverUtils.xpathClick(wait, linkableView);

        webDriverUtils.byIsDisplayed(wait, By.xpath("//div[contains(., 'Annotation successfully linked')]"));
        webDriverUtils.waitUntilByEmpty(wait, By.xpath("//div[contains(., 'Annotation successfully linked')]"));
    }

    public void verifyLinkedAnnotationInDetails(Wait<WebDriver> wait) {
        String cell = "(//div[contains(@class, 'map-cell')])[1]";

        webDriverUtils.byIsDisplayed(
            wait,
            By.xpath(
                cell + "//div[contains(@class, 'annotation-details-container')]"
                    + "//tr[.//h5[contains(normalize-space(), 'Linked annotations')]]"
                    + "//div[contains(@class, 'annot-preview')]"
            )
        );
    }

    public void unlinkAnnotationFromView(Wait<WebDriver> wait) {
        String cell = "(//div[contains(@class, 'map-cell')])[1]";
        String linkBlock = cell + "//div[contains(@class, 'buttons') and ./div[contains(@class, "
            + "'special-paste-selection')]/button[.//i[contains(@class, 'fa-link')] "
            + "and not(.//i[contains(@class, 'fa-paste')])]]";

        webDriverUtils.xpathClick(wait, linkBlock + "/button");
        webDriverUtils.clickButtonByText(wait, "Confirm");

        webDriverUtils.byIsDisplayed(wait, By.xpath("//div[contains(., 'Annotation successfully unlinked')]"));
        webDriverUtils.waitUntilByEmpty(wait, By.xpath("//div[contains(., 'Annotation successfully unlinked')]"));
    }

    public void verifyAnnotationUnlinkedInDetails(Wait<WebDriver> wait) {
        String cell = "(//div[contains(@class, 'map-cell')])[1]";

        webDriverUtils.byIsDisplayed(
            wait,
            By.xpath(
                cell + "//div[contains(@class, 'annotation-details-container')]"
                    + "//tr[.//h5[contains(normalize-space(), 'Linked annotations')]]"
                    + "//em[contains(normalize-space(), 'No linked annotation')]"
            )
        );
    }

    public void addTagToImage(Wait<WebDriver> wait, String imageName, String tagName) {
        webDriverUtils.xpathClick(
            wait,
            "//tr[.//td[@data-label='Name']//span[contains(., '" + imageName + "')]]"
                + "//td[contains(@class,'chevron-cell')]//a[@role='button']"
        );
        webDriverUtils.byClick(wait, By.cssSelector("button.add-tag"));
        webDriverUtils.bySendKeys(wait, By.cssSelector(".modal-card .taginput input"), tagName);
        webDriverUtils.xpathClick(
            wait,
            "//a[contains(@class, 'dropdown-item')][.//span[normalize-space()='" + tagName + "']]"
        );
        webDriverUtils.xpathClick(
            wait,
            "//footer[contains(@class, 'modal-card-foot')]//button[normalize-space()='Add']"
        );
        webDriverUtils.byIsDisplayed(
            wait,
            By.xpath("//div[contains(., 'The selected tags were correctly associated')]")
        );
        webDriverUtils.byIsDisplayed(
            wait,
            By.xpath("//div[contains(@class, 'tags-wrapper')]//*[contains(., '" + tagName.toUpperCase() + "')]")
        );
    }
}
