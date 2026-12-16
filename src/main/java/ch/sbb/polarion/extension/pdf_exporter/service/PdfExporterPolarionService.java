package ch.sbb.polarion.extension.pdf_exporter.service;

import ch.sbb.polarion.extension.generic.service.PolarionCollectionExecutor;
import ch.sbb.polarion.extension.generic.service.PolarionService;
import ch.sbb.polarion.extension.generic.settings.GenericNamedSettings;
import ch.sbb.polarion.extension.generic.settings.NamedSettings;
import ch.sbb.polarion.extension.generic.settings.NamedSettingsRegistry;
import ch.sbb.polarion.extension.generic.settings.SettingId;
import ch.sbb.polarion.extension.generic.settings.SettingName;
import ch.sbb.polarion.extension.generic.util.ScopeUtils;
import ch.sbb.polarion.extension.pdf_exporter.rest.model.attachments.TestRunAttachment;
import ch.sbb.polarion.extension.pdf_exporter.util.TestRunAttachmentUtils;
import ch.sbb.polarion.extension.pdf_exporter.rest.model.settings.authorization.AuthorizationModel;
import ch.sbb.polarion.extension.pdf_exporter.rest.model.settings.stylepackage.DocIdentifier;
import ch.sbb.polarion.extension.pdf_exporter.rest.model.settings.stylepackage.StylePackageModel;
import ch.sbb.polarion.extension.pdf_exporter.rest.model.settings.stylepackage.StylePackageWeightInfo;
import ch.sbb.polarion.extension.pdf_exporter.settings.AuthorizationSettings;
import ch.sbb.polarion.extension.pdf_exporter.settings.StylePackageSettings;
import ch.sbb.polarion.extension.pdf_exporter.settings.StylePackageVisibilitySettings;
import com.polarion.alm.projects.IProjectService;
import com.polarion.alm.shared.api.model.document.DocumentReference;
import com.polarion.alm.shared.api.model.space.SpaceReference;
import com.polarion.alm.shared.api.transaction.TransactionalExecutor;
import com.polarion.alm.projects.model.IUniqueObject;
import com.polarion.alm.tracker.ITestManagementService;
import com.polarion.alm.tracker.ITrackerService;
import com.polarion.alm.tracker.model.IModule;
import com.polarion.alm.tracker.model.IRichPage;
import com.polarion.alm.tracker.model.ITestRun;
import com.polarion.alm.tracker.model.IWorkItem;
import com.polarion.alm.tracker.model.ITestRunAttachment;
import com.polarion.alm.tracker.model.ITrackerProject;
import com.polarion.core.util.StringUtils;
import com.polarion.platform.IPlatformService;
import com.polarion.platform.persistence.IDataService;
import com.polarion.platform.security.ISecurityService;
import com.polarion.platform.service.repository.IRepositoryService;
import com.polarion.subterra.base.data.identification.IContextId;
import com.polarion.portal.internal.server.navigation.TestManagementServiceAccessor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

public class PdfExporterPolarionService extends PolarionService {

    protected final ITestManagementService testManagementService;

    public PdfExporterPolarionService() {
        super();
        this.testManagementService = new TestManagementServiceAccessor().getTestingService();
    }

    public PdfExporterPolarionService(
            @NotNull ITrackerService trackerService,
            @NotNull IProjectService projectService,
            @NotNull ISecurityService securityService,
            @NotNull IPlatformService platformService,
            @NotNull IRepositoryService repositoryService,
            @NotNull ITestManagementService testManagementService
    ) {
        super(trackerService, projectService, securityService, platformService, repositoryService);
        this.testManagementService = testManagementService;
    }

    public @Nullable ITrackerProject getProjectFromScope(@Nullable String scope) {
        ITrackerProject project = null;

        if (scope != null && !scope.isEmpty()) {
            String projectId = ScopeUtils.getProjectFromScope(scope);
            if (projectId == null) {
                throw new IllegalArgumentException(String.format("Wrong scope format: %s. Should be of form 'project/{projectId}/'", scope));
            } else {
                project = getTrackerProject(projectId);
            }
        }
        return project;
    }

    public Collection<StylePackageWeightInfo> getStylePackagesWeights(@Nullable String scope) {
        StylePackageSettings stylePackageSettings = (StylePackageSettings) NamedSettingsRegistry.INSTANCE.getByFeatureName(StylePackageSettings.FEATURE_NAME);
        Collection<SettingName> stylePackageNames = stylePackageSettings.readNames(scope == null ? "" : scope);
        return stylePackageNames.stream()
                .map(settingName -> StylePackageWeightInfo.builder()
                        .name(settingName.getName())
                        .scope(settingName.getScope())
                        .weight(stylePackageSettings.read(settingName.getScope(), SettingId.fromName(settingName.getName()), null).getWeight())
                        .build())
                .toList();
    }

    public void updateStylePackagesWeights(@NotNull List<StylePackageWeightInfo> weightInfos) {
        StylePackageSettings stylePackageSettings = (StylePackageSettings) NamedSettingsRegistry.INSTANCE.getByFeatureName(StylePackageSettings.FEATURE_NAME);
        for (StylePackageWeightInfo weightInfo : weightInfos) {
            StylePackageModel model = stylePackageSettings.read(weightInfo.getScope(), SettingId.fromName(weightInfo.getName()), null);
            if (!Objects.equals(model.getWeight(), weightInfo.getWeight())) { // skip unnecessary updates
                model.setWeight(weightInfo.getWeight());
                stylePackageSettings.save(weightInfo.getScope(), SettingId.fromName(weightInfo.getName()), model);
            }
        }
    }

    public Collection<SettingName> getSuitableStylePackages(@NotNull List<DocIdentifier> docIdentifiers) {
        if (docIdentifiers.isEmpty()) {
            return new ArrayList<>();
        }
        StylePackageSettings stylePackageSettings = (StylePackageSettings) NamedSettingsRegistry.INSTANCE.getByFeatureName(StylePackageSettings.FEATURE_NAME);
        // if user mixes items from different projects then we can use only 'default'-level style packages
        String stylePackageScope = ScopeUtils.getScopeFromProject(docIdentifiers.stream().map(DocIdentifier::getProjectId).distinct().count() == 1 ? docIdentifiers.get(0).getProjectId() : GenericNamedSettings.DEFAULT_SCOPE);
        // that fallback offers exactly the style packages a project hiding the global level may not use,
        // so as soon as one of the projects hides them only 'Default' is left to offer
        if (GenericNamedSettings.DEFAULT_SCOPE.equals(stylePackageScope) && anyProjectHidesGlobalStylePackages(docIdentifiers)) {
            return List.of(SettingName.builder().id(NamedSettings.DEFAULT_NAME).name(NamedSettings.DEFAULT_NAME).scope(GenericNamedSettings.DEFAULT_SCOPE).build());
        }
        Collection<SettingName> stylePackageNames = stylePackageSettings.readNames(stylePackageScope);
        List<DocIdentifier> resolvedIdentifiers = docIdentifiers.stream().map(this::atCollectionRevision).toList();
        List<SettingName> names = stylePackageNames.stream().filter(stylePackageName -> resolvedIdentifiers.stream().allMatch(
                i -> isStylePackageSuitable(i, stylePackageSettings, stylePackageScope, stylePackageName))).toList();
        Map<SettingName, Float> weightsMap = new HashMap<>();
        names.forEach(name -> weightsMap.put(name, stylePackageSettings.read(name.getScope(), SettingId.fromName(name.getName()), null).getWeight()));
        return names.stream().sorted((o1, o2) -> {
            int compareResult = weightsMap.get(o2).compareTo(weightsMap.get(o1));
            return compareResult == 0 ? o1.getName().compareToIgnoreCase(o2.getName()) : compareResult;
        }).toList();
    }

    public @NotNull StylePackageModel getMostSuitableStylePackageModel(@NotNull DocIdentifier docIdentifier) {
        StylePackageSettings stylePackageSettings = (StylePackageSettings) NamedSettingsRegistry.INSTANCE.getByFeatureName(StylePackageSettings.FEATURE_NAME);
        // if user mixes items from different projects then we can use only 'default'-level style packages
        String stylePackageScope = ScopeUtils.getScopeFromProject(docIdentifier.getProjectId());
        Collection<SettingName> stylePackageNames = stylePackageSettings.readNames(stylePackageScope);
        DocIdentifier resolvedIdentifier = atCollectionRevision(docIdentifier);
        List<SettingName> names = stylePackageNames.stream().filter(stylePackageName ->
                isStylePackageSuitable(resolvedIdentifier, stylePackageSettings, stylePackageScope, stylePackageName)).toList();
        Map<SettingName, Float> weightsMap = new HashMap<>();
        names.forEach(name -> weightsMap.put(name, stylePackageSettings.read(name.getScope(), SettingId.fromName(name.getName()), null).getWeight()));
        SettingName mostSuitableName = names.stream().min((o1, o2) -> {
            int compareResult = weightsMap.get(o2).compareTo(weightsMap.get(o1));
            return compareResult == 0 ? o1.getName().compareToIgnoreCase(o2.getName()) : compareResult;
        }).orElse(null);

        return mostSuitableName != null ? stylePackageSettings.read(stylePackageScope, SettingId.fromName(mostSuitableName.getName()), null) : stylePackageSettings.defaultValues();
    }

    private boolean anyProjectHidesGlobalStylePackages(@NotNull List<DocIdentifier> docIdentifiers) {
        StylePackageVisibilitySettings stylePackageVisibilitySettings = StylePackageVisibilitySettings.registered();
        if (stylePackageVisibilitySettings == null) {
            return false;
        }
        return docIdentifiers.stream()
                .map(DocIdentifier::getProjectId)
                .distinct()
                .anyMatch(projectId -> stylePackageVisibilitySettings.isGlobalStylePackagesHidden(ScopeUtils.getScopeFromProject(projectId)));
    }

    /**
     * A document opened from a collection has no revision of its own: the collection holds it at one, which the export
     * reads too, see {@code ModelObjectProvider.getDocument}.
     */
    private @NotNull DocIdentifier atCollectionRevision(@NotNull DocIdentifier docIdentifier) {
        String projectId = docIdentifier.getProjectId();
        String spaceId = docIdentifier.getSpaceId();
        if (docIdentifier.getRevision() != null || StringUtils.isEmpty(docIdentifier.getCollection())
                || StringUtils.isEmpty(projectId) || StringUtils.isEmpty(spaceId) || StringUtils.isEmpty(docIdentifier.getDocumentName())) {
            return docIdentifier;
        }
        DocumentReference document = new DocumentReference(new SpaceReference(projectId, spaceId), docIdentifier.getDocumentName());
        String revision = TransactionalExecutor.executeSafelyInReadOnlyTransaction(transaction ->
                PolarionCollectionExecutor.resolveDocument(projectId, docIdentifier.getCollection(), document, transaction).requestedRevision());
        return DocIdentifier.builder()
                .projectId(projectId)
                .spaceId(spaceId)
                .documentName(docIdentifier.getDocumentName())
                .revision(revision)
                .collection(docIdentifier.getCollection())
                .build();
    }

    private boolean isStylePackageSuitable(@NotNull DocIdentifier docIdentifier,
                                           @NotNull StylePackageSettings stylePackageSettings, @NotNull String stylePackageScope, @NotNull SettingName stylePackageName) {
        StylePackageModel model = stylePackageSettings.read(stylePackageScope, SettingId.fromName(stylePackageName.getName()), null);

        if (StringUtils.isEmpty(model.getMatchingQuery())) {
            return true;
        } else {
            IDataService dataService = getTrackerService().getDataService();
            return Stream.of(IModule.PROTO, IRichPage.PROTO, ITestRun.PROTO)
                    .flatMap(proto -> searchInstancesSafe(dataService, proto, model.getMatchingQuery(), docIdentifier.getRevision()))
                    .filter(document -> !document.isUnresolvable())
                    .anyMatch(suitableDocument -> sameDocument(docIdentifier.getProjectId(), docIdentifier.getSpaceId(), docIdentifier.getDocumentName(), suitableDocument));
        }
    }

    @SuppressWarnings({"unchecked", "java:S1166"})
    private Stream<IUniqueObject> searchInstancesSafe(@NotNull IDataService dataService, @NotNull String proto, @NotNull String query, @Nullable String revision) {
        try {
            Collection<IUniqueObject> found = revision != null
                    ? dataService.searchInstancesInBaseline(proto, query, "name", revision)
                    : dataService.searchInstances(proto, query, "name");
            return found.stream();
        } catch (Exception e) {
            return Stream.empty();
        }
    }

    private boolean sameDocument(@Nullable String projectId, @Nullable String spaceId, @NotNull String documentName, @NotNull IUniqueObject document) {
        if (!Objects.equals(projectId, document.getProjectId())) {
            return false;
        }
        return switch (document) {
            case IModule module -> spaceId != null && (spaceId + "/" + documentName).equals(module.getModuleLocation().getLocationPath());
            case IRichPage page -> spaceId != null && spaceId.equals(page.getSpaceId()) && documentName.equals(page.getPageName());
            case ITestRun testRun -> documentName.equals(testRun.getId());
            default -> false;
        };
    }

    public void validateWorkItemsQuery(@Nullable String query) {
        if (query == null || StringUtils.isEmpty(query)) {
            return;
        }
        try {
            // limit=1: forces query parsing (Lucene syntax validation) without loading
            // potentially thousands of matching work items just to verify the syntax.
            getTrackerService().getDataService().searchInstances(IWorkItem.PROTO, query, null, 1);
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid work items query: " + e.getMessage(), e);
        }
    }

    public @NotNull ITestRun getTestRun(@NotNull String projectId, @NotNull String testRunId, @Nullable String revision) {
        ITestRun testRun = testManagementService.getTestRun(projectId, testRunId, revision);
        if (testRun.isUnresolvable()) {
            throw new IllegalArgumentException("Test run with id '%s' not found in project '%s'".formatted(testRunId, projectId));
        }
        return testRun;
    }

    public @NotNull List<TestRunAttachment> getTestRunAttachments(@NotNull String projectId, @NotNull String testRunId, @Nullable String revision, @Nullable String filter, @Nullable String testCaseFilterFieldId) {
        ITestRun testRun = getTestRun(projectId, testRunId, revision);
        return TestRunAttachmentUtils.selectAttachments(testRun, filter, testCaseFilterFieldId).stream()
                .map(TestRunAttachment::fromAttachment)
                .toList();
    }

    public @NotNull ITestRunAttachment getTestRunAttachment(@NotNull String projectId, @NotNull String testRunId, @NotNull String attachmentId, @Nullable String revision) {
        ITestRun testRun = getTestRun(projectId, testRunId, revision);
        ITestRunAttachment testRunAttachment = testRun.getAttachment(attachmentId);
        if (testRunAttachment == null) {
            throw new IllegalArgumentException("Attachment with id '%s' not found in test run '%s/%s'".formatted(attachmentId, projectId, testRunId));
        }
        return testRunAttachment;
    }

    /**
     * Checks whether the current user is allowed to export documents to PDF for the given project.
     * <p>
     * Reads the {@link AuthorizationModel} configured for the project scope (with the usual global-scope
     * fallback of the settings framework). When no roles are configured the export is unrestricted and
     * everyone is allowed. Otherwise the user must hold at least one of the configured global roles, or —
     * when a project is given — one of the configured roles within that project's context.
     *
     * @param projectId project to export from, or {@code null} for a project-less export (only global roles apply)
     * @return {@code true} if the current user may export
     */
    public boolean userAuthorizedForExport(@Nullable String projectId) {
        AuthorizationModel authorizationModel = (AuthorizationModel)
                NamedSettingsRegistry.INSTANCE.getByFeatureName(AuthorizationSettings.FEATURE_NAME).read(
                        ScopeUtils.getScopeFromProject(projectId), SettingId.fromName(NamedSettings.DEFAULT_NAME), null);

        if (authorizationModel.isUnrestricted()) {
            return true;
        }

        List<String> allowedRoles = authorizationModel.getAllRoles();
        String currentUser = securityService.getCurrentUser();

        Collection<String> globalRoles = securityService.getRolesForUser(currentUser);
        if (globalRoles.stream().anyMatch(allowedRoles::contains)) {
            return true;
        }

        if (projectId != null) {
            IContextId projectContext = getTrackerProject(projectId).getContextId();
            Collection<String> projectRoles = securityService.getRolesForUser(currentUser, projectContext);
            return projectRoles.stream().anyMatch(allowedRoles::contains);
        }
        return false;
    }
}
