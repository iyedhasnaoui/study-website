package com.studywebsite.service.roadmap;

import com.studywebsite.dto.RoadmapGraphSaveDto;
import com.studywebsite.model.ModerationStatus;
import com.studywebsite.model.Roadmap;
import com.studywebsite.model.RoadmapEdge;
import com.studywebsite.model.RoadmapLinkTarget;
import com.studywebsite.model.RoadmapNodeLink;
import com.studywebsite.model.RoadmapNode;
import com.studywebsite.model.RoadmapNodeType;
import com.studywebsite.model.User;
import com.studywebsite.repository.RoadmapNodeRepository;
import com.studywebsite.repository.RoadmapRepository;
import com.studywebsite.security.AuthenticatedUserPrincipal;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityNotFoundException;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Edits of an approved roadmap wait in a pending revision: a full copy of its title, description,
 * tags and graph. Readers keep seeing the approved roadmap; its author and administrators see the
 * revision. Approval copies the revision over the published roadmap.
 *
 * <p>The pending graph is stored as JSON. Nodes that exist in the published graph keep their ids;
 * nodes added in the revision get negative ids until it is approved.
 */
@Service
@RequiredArgsConstructor
public class RoadmapRevisionService {

    private final RoadmapGraphService graphService;
    private final RoadmapGraphValidator validator;
    private final RoadmapRepository roadmapRepository;
    private final RoadmapNodeRepository nodeRepository;
    private final ObjectMapper objectMapper;
    private final RoadmapLinkService linkService;

    @PersistenceContext
    private EntityManager entityManager;

    public record Snapshot(List<SnapshotNode> nodes, List<SnapshotEdge> edges) {
    }

    public record SnapshotNode(Long id, String title, String description, String content,
                               RoadmapNodeType nodeType, Double positionX, Double positionY,
                               Boolean gate, Long linkedRoadmapId, List<SnapshotLink> links) {
        public SnapshotNode {
            // Revisions saved before steps had links carry none.
            links = links == null ? List.of() : List.copyOf(links);
        }
    }

    public record SnapshotLink(RoadmapLinkTarget targetType, Long targetId, String url, String label) {
        static SnapshotLink of(RoadmapNodeLink link) {
            return new SnapshotLink(link.getTargetType(), link.getTargetId(), link.getUrl(), link.getLabel());
        }

        RoadmapNodeLink toLink() {
            return new RoadmapNodeLink(targetType, targetId, url, label);
        }
    }

    public record SnapshotEdge(Long sourceId, Long targetId) {
    }

    /**
     * What a revision changes in the graph, for the admin review page. Node ids are the revision's
     * (negative for added nodes), so the pending graph preview can highlight them.
     */
    public record GraphDiff(List<NodeChange> addedNodes, List<NodeChange> removedNodes, List<NodeChange> changedNodes,
                            List<EdgeChange> addedEdges, List<EdgeChange> removedEdges) {
    }

    /** `changes` is empty for added and removed nodes. */
    public record NodeChange(Long id, String title, RoadmapNodeType nodeType, List<FieldChange> changes) {
    }

    /**
     * `field` is one of title, subtitle, notes, type, gate, position, linkedRoadmap, links; values are raw
     * (null = empty). For links, each value holds one line per link.
     */
    public record FieldChange(String field, String before, String after) {
    }

    public record EdgeChange(Long sourceId, String sourceTitle, Long targetId, String targetTitle) {
    }

    /** The revision's graph as unsaved entities, only for the response mappers. */
    public record Graph(List<RoadmapNode> nodes, List<RoadmapEdge> edges) {
    }

    /** Whether edits must wait in a revision instead of changing what readers see. */
    public boolean editsGoToRevision(Roadmap roadmap) {
        return roadmap.getRevisionStatus() != null
                || roadmap.getModerationStatus() == null
                || roadmap.getModerationStatus() == ModerationStatus.APPROVED;
    }

    /** The author and administrators see the pending revision; everyone else the approved roadmap. */
    public boolean showsRevision(Roadmap roadmap, AuthenticatedUserPrincipal principal) {
        if (roadmap.getRevisionStatus() == null || principal == null) return false;
        return principal.isAdmin()
                || (roadmap.getAuthor() != null && principal.userId().equals(roadmap.getAuthor().getId()));
    }

    /**
     * Starts a revision as a copy of the published roadmap (unless one is open) and sends it to review.
     * Bumps the version on every change, so an administrator cannot approve a revision that changed
     * after they reviewed it. Must run inside the caller's transaction.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void open(Roadmap roadmap) {
        if (roadmap.getRevisionStatus() == null) {
            // Readers keep the published date; a new edit also replaces the note about a rejected one.
            if (roadmap.getPublishedUpdatedAt() == null) roadmap.setPublishedUpdatedAt(roadmap.getUpdatedAt());
            roadmap.setEditRejectedAt(null);
            roadmap.setEditRejectionNote(null);
            roadmap.setApprovalNote(null);
            roadmap.setPendingTitle(roadmap.getTitle());
            roadmap.setPendingDescription(roadmap.getDescription());
            roadmap.getPendingTags().clear();
            roadmap.getPendingTags().addAll(roadmap.getTags());
            roadmap.getPendingInstitutionOrder().clear();
            roadmap.getPendingInstitutionOrder().addAll(roadmap.getInstitutionOrder());
            roadmap.setPendingGraph(write(publishedSnapshot(roadmap.getId())));
        }
        roadmap.setRevisionSubmittedById(com.studywebsite.security.CurrentUser.require().userId());
        roadmap.setRevisionStatus(ModerationStatus.PENDING);
        roadmap.setRevisionNote(null);
        Roadmap managed = entityManager.contains(roadmap) ? roadmap : entityManager.merge(roadmap);
        entityManager.lock(managed, LockModeType.OPTIMISTIC_FORCE_INCREMENT);
    }

    /** Replaces the revision's graph, with the same rules as saving the published graph. */
    public void saveGraph(Roadmap roadmap, RoadmapGraphSaveDto payload) {
        graphService.validatePayload(payload);
        Map<Long, SnapshotNode> known = new HashMap<>();
        snapshot(roadmap).nodes().forEach(node -> known.put(node.id(), node));
        long nextId = Math.min(0, known.keySet().stream().mapToLong(Long::longValue).min().orElse(0)) - 1;

        Map<String, Long> idsByRef = new HashMap<>();
        Set<Long> usedIds = new HashSet<>();
        List<SnapshotNode> nodes = new ArrayList<>();
        for (RoadmapGraphSaveDto.NodeInput input : payload.getNodes()) {
            Long id = input.getId();
            if (id != null && !known.containsKey(id)) {
                throw new InvalidRoadmapGraphException("Node " + id + " does not belong to this roadmap");
            }
            if (id == null) id = nextId--;
            if (!usedIds.add(id)) {
                throw new InvalidRoadmapGraphException("Node " + id + " appears twice in the graph");
            }
            SnapshotNode previous = known.get(id);
            nodes.add(new SnapshotNode(id, input.getTitle().trim(), blankToNull(input.getDescription()),
                    input.getContent(),
                    input.getNodeType() == null ? RoadmapNodeType.PRIMARY : input.getNodeType(),
                    input.getPositionX(), input.getPositionY(), Boolean.TRUE.equals(input.getGate()),
                    previous == null ? null : previous.linkedRoadmapId(),
                    RoadmapLinkService.normalize(input.getLinks(), input.getTitle()).stream()
                            .map(SnapshotLink::of).toList()));
            idsByRef.put(input.getRef(), id);
        }

        List<SnapshotEdge> edges = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (RoadmapGraphSaveDto.EdgeInput input : payload.getEdges()) {
            Long source = idsByRef.get(input.getSourceRef());
            Long target = idsByRef.get(input.getTargetRef());
            if (seen.add(source + "->" + target)) edges.add(new SnapshotEdge(source, target));
        }
        roadmap.setPendingGraph(write(new Snapshot(nodes, edges)));
    }

    /** The links each step has now: in the open revision, else in the published graph. Keyed by node id. */
    public Map<Long, List<RoadmapNodeLink>> currentLinks(Roadmap roadmap) {
        Map<Long, List<RoadmapNodeLink>> links = new HashMap<>();
        snapshot(roadmap).nodes().forEach(node ->
                links.put(node.id(), node.links().stream().map(SnapshotLink::toLink).toList()));
        return links;
    }

    /** Splits a step of the revision into a new roadmap (queued like any new one); the revision keeps a link. */
    public Roadmap extract(Roadmap roadmap, Long nodeId, User author) {
        Snapshot snapshot = snapshot(roadmap);
        Graph graph = graph(roadmap, snapshot);
        RoadmapNode origin = graph.nodes().stream()
                .filter(node -> node.getId().equals(nodeId))
                .findFirst()
                .orElseThrow(() -> new EntityNotFoundException("Roadmap node not found"));
        Set<Long> moving = graphService.branchToExtract(origin, graph.nodes(), graph.edges());
        Roadmap extracted = graphService.copyBranch(origin, moving, graph.nodes(), graph.edges(), author);

        List<SnapshotNode> nodes = snapshot.nodes().stream()
                .filter(node -> !moving.contains(node.id()))
                .map(node -> node.id().equals(nodeId) ? withLink(node, extracted.getId()) : node)
                .toList();
        List<SnapshotEdge> edges = snapshot.edges().stream()
                .filter(edge -> !moving.contains(edge.sourceId()) && !moving.contains(edge.targetId()))
                .toList();
        Snapshot remaining = new Snapshot(nodes, edges);
        validator.validate(shapeOf(remaining));
        roadmap.setPendingGraph(write(remaining));
        return extracted;
    }

    /** The graph changes of the open revision against the published graph; null without a revision. */
    public GraphDiff diff(Roadmap roadmap) {
        if (roadmap.getRevisionStatus() == null) return null;
        Snapshot published = publishedSnapshot(roadmap.getId());
        Snapshot pending = snapshot(roadmap);
        List<RoadmapNodeLink> allLinks = new ArrayList<>();
        Stream.concat(published.nodes().stream(), pending.nodes().stream())
                .forEach(node -> node.links().forEach(link -> allLinks.add(link.toLink())));
        Map<String, RoadmapLinkService.Resolution> titles =
                linkService.resolve(allLinks, com.studywebsite.security.CurrentUser.find().orElse(null));
        Map<Long, SnapshotNode> before = new LinkedHashMap<>();
        published.nodes().forEach(node -> before.put(node.id(), node));
        Map<Long, SnapshotNode> after = new LinkedHashMap<>();
        pending.nodes().forEach(node -> after.put(node.id(), node));

        List<NodeChange> added = new ArrayList<>();
        List<NodeChange> changed = new ArrayList<>();
        for (SnapshotNode node : pending.nodes()) {
            SnapshotNode old = before.get(node.id());
            if (old == null) {
                added.add(new NodeChange(node.id(), node.title(), node.nodeType(), List.of()));
                continue;
            }
            List<FieldChange> changes = fieldChanges(old, node, titles);
            if (!changes.isEmpty()) changed.add(new NodeChange(node.id(), node.title(), node.nodeType(), changes));
        }
        List<NodeChange> removed = published.nodes().stream()
                .filter(node -> !after.containsKey(node.id()))
                .map(node -> new NodeChange(node.id(), node.title(), node.nodeType(), List.of()))
                .toList();

        Set<SnapshotEdge> publishedEdges = new HashSet<>(published.edges());
        Set<SnapshotEdge> pendingEdges = new HashSet<>(pending.edges());
        List<EdgeChange> addedEdges = pending.edges().stream()
                .filter(edge -> !publishedEdges.contains(edge))
                .map(edge -> edgeChange(edge, after))
                .toList();
        List<EdgeChange> removedEdges = published.edges().stream()
                .filter(edge -> !pendingEdges.contains(edge))
                .map(edge -> edgeChange(edge, before))
                .toList();
        return new GraphDiff(added, removed, changed, addedEdges, removedEdges);
    }

    private static List<FieldChange> fieldChanges(SnapshotNode before, SnapshotNode after,
                                                  Map<String, RoadmapLinkService.Resolution> titles) {
        List<FieldChange> changes = new ArrayList<>();
        addChange(changes, "title", before.title(), after.title());
        addChange(changes, "subtitle", blankToNull(before.description()), blankToNull(after.description()));
        addChange(changes, "notes", blankToNull(before.content()), blankToNull(after.content()));
        addChange(changes, "type", name(before.nodeType()), name(after.nodeType()));
        addChange(changes, "gate", String.valueOf(Boolean.TRUE.equals(before.gate())),
                String.valueOf(Boolean.TRUE.equals(after.gate())));
        if (!java.util.Objects.equals(before.positionX(), after.positionX())
                || !java.util.Objects.equals(before.positionY(), after.positionY())) {
            changes.add(new FieldChange("position", null, null));
        }
        addChange(changes, "linkedRoadmap", before.linkedRoadmapId() == null ? null : before.linkedRoadmapId().toString(),
                after.linkedRoadmapId() == null ? null : after.linkedRoadmapId().toString());
        if (!before.links().equals(after.links())) {
            changes.add(new FieldChange("links", describeLinks(before, titles), describeLinks(after, titles)));
        }
        return changes;
    }

    private static String describeLinks(SnapshotNode node, Map<String, RoadmapLinkService.Resolution> titles) {
        return RoadmapLinkService.describe(node.links().stream().map(SnapshotLink::toLink).toList(), titles);
    }

    private static void addChange(List<FieldChange> changes, String field, String before, String after) {
        if (!java.util.Objects.equals(before, after)) changes.add(new FieldChange(field, before, after));
    }

    private static String name(RoadmapNodeType type) {
        return (type == null ? RoadmapNodeType.PRIMARY : type).name();
    }

    private static EdgeChange edgeChange(SnapshotEdge edge, Map<Long, SnapshotNode> nodes) {
        SnapshotNode source = nodes.get(edge.sourceId());
        SnapshotNode target = nodes.get(edge.targetId());
        return new EdgeChange(edge.sourceId(), source == null ? null : source.title(),
                edge.targetId(), target == null ? null : target.title());
    }

    /** Approval: the revision becomes the published roadmap. Must run inside the caller's transaction. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void publish(Roadmap roadmap) {
        Snapshot pending = snapshot(roadmap);
        Snapshot published = publishedSnapshot(roadmap.getId());
        // A revision that only changed the details leaves the graph rows (and their ids) alone.
        if (!new HashSet<>(pending.nodes()).equals(new HashSet<>(published.nodes()))
                || !new HashSet<>(pending.edges()).equals(new HashSet<>(published.edges()))) {
            replacePublishedGraph(roadmap, pending, published);
        }
        roadmap.setTitle(roadmap.getPendingTitle());
        roadmap.setDescription(roadmap.getPendingDescription());
        roadmap.getTags().clear();
        roadmap.getTags().addAll(roadmap.getPendingTags());
        roadmap.getInstitutionOrder().clear();
        roadmap.getInstitutionOrder().addAll(roadmap.getPendingInstitutionOrder());
        roadmap.setPublishedUpdatedAt(java.time.LocalDateTime.now());
        roadmap.setEditRejectedAt(null);
        roadmap.setEditRejectionNote(null);
        clear(roadmap);
    }

    /** Drops the revision without publishing it. */
    public void clear(Roadmap roadmap) {
        roadmap.setPendingTitle(null);
        roadmap.setPendingDescription(null);
        roadmap.getPendingTags().clear();
        roadmap.getPendingInstitutionOrder().clear();
        roadmap.setPendingGraph(null);
        roadmap.setRevisionStatus(null);
        roadmap.setRevisionSubmittedById(null);
        roadmap.setRevisionNote(null);
    }

    /** A detached copy carrying the revision's details and status, only for the response mappers. */
    public Roadmap view(Roadmap roadmap) {
        Roadmap view = new Roadmap();
        view.setId(roadmap.getId());
        view.setAuthor(roadmap.getAuthor());
        view.setCreatedAt(roadmap.getCreatedAt());
        view.setUpdatedAt(roadmap.getUpdatedAt());
        view.setVersion(roadmap.getVersion());
        view.setTitle(roadmap.getPendingTitle());
        view.setDescription(roadmap.getPendingDescription());
        view.setTags(new HashSet<>(roadmap.getPendingTags()));
        view.setInstitutionOrder(new java.util.ArrayList<>(roadmap.getPendingInstitutionOrder()));
        view.setModerationStatus(roadmap.getRevisionStatus());
        view.setModerationNote(roadmap.getRevisionNote());
        return view;
    }

    public Graph graph(Roadmap roadmap) {
        return graph(roadmap, snapshot(roadmap));
    }

    private Graph graph(Roadmap roadmap, Snapshot snapshot) {
        Map<Long, RoadmapNode> nodes = new LinkedHashMap<>();
        for (SnapshotNode source : snapshot.nodes()) {
            RoadmapNode node = new RoadmapNode();
            node.setId(source.id());
            node.setRoadmap(roadmap);
            node.setTitle(source.title());
            node.setDescription(source.description());
            node.setContent(source.content());
            node.setNodeType(source.nodeType());
            node.setPositionX(source.positionX());
            node.setPositionY(source.positionY());
            node.setGate(source.gate());
            node.setLinkedRoadmapId(source.linkedRoadmapId());
            source.links().forEach(link -> node.getLinks().add(link.toLink()));
            nodes.put(source.id(), node);
        }
        List<RoadmapEdge> edges = new ArrayList<>();
        for (SnapshotEdge source : snapshot.edges()) {
            RoadmapEdge edge = new RoadmapEdge();
            edge.setRoadmap(roadmap);
            edge.setSourceNode(nodes.get(source.sourceId()));
            edge.setTargetNode(nodes.get(source.targetId()));
            edges.add(edge);
        }
        return new Graph(new ArrayList<>(nodes.values()), edges);
    }

    private void replacePublishedGraph(Roadmap roadmap, Snapshot pending, Snapshot published) {
        Set<Long> publishedIds = new HashSet<>();
        published.nodes().forEach(node -> publishedIds.add(node.id()));

        RoadmapGraphSaveDto payload = new RoadmapGraphSaveDto();
        for (SnapshotNode node : pending.nodes()) {
            RoadmapGraphSaveDto.NodeInput input = new RoadmapGraphSaveDto.NodeInput();
            input.setId(publishedIds.contains(node.id()) ? node.id() : null);
            input.setRef(ref(node.id()));
            input.setTitle(node.title());
            input.setDescription(node.description());
            input.setContent(node.content());
            input.setNodeType(node.nodeType());
            input.setPositionX(node.positionX());
            input.setPositionY(node.positionY());
            input.setGate(node.gate());
            input.setLinks(node.links().stream().map(RoadmapRevisionService::linkInput).toList());
            payload.getNodes().add(input);
        }
        for (SnapshotEdge edge : pending.edges()) {
            RoadmapGraphSaveDto.EdgeInput input = new RoadmapGraphSaveDto.EdgeInput();
            input.setSourceRef(ref(edge.sourceId()));
            input.setTargetRef(ref(edge.targetId()));
            payload.getEdges().add(input);
        }

        Map<String, RoadmapNode> saved = graphService.saveGraph(roadmap, payload);
        // Links to split-off roadmaps come from the revision, never from a client payload.
        for (SnapshotNode node : pending.nodes()) {
            Long link = node.linkedRoadmapId();
            saved.get(ref(node.id())).setLinkedRoadmapId(
                    link != null && roadmapRepository.existsById(link) ? link : null);
        }
        nodeRepository.saveAll(saved.values());
        nodeRepository.flush();
    }

    private Snapshot snapshot(Roadmap roadmap) {
        if (roadmap.getPendingGraph() == null) return publishedSnapshot(roadmap.getId());
        return objectMapper.readValue(roadmap.getPendingGraph(), Snapshot.class);
    }

    private Snapshot publishedSnapshot(Long roadmapId) {
        List<SnapshotNode> nodes = graphService.findNodes(roadmapId).stream()
                .map(node -> new SnapshotNode(node.getId(), node.getTitle(), node.getDescription(), node.getContent(),
                        node.getNodeType(), node.getPositionX(), node.getPositionY(), node.getGate(),
                        node.getLinkedRoadmapId(), node.getLinks().stream().map(SnapshotLink::of).toList()))
                .toList();
        List<SnapshotEdge> edges = graphService.findEdges(roadmapId).stream()
                .map(edge -> new SnapshotEdge(edge.getSourceNode().getId(), edge.getTargetNode().getId()))
                .toList();
        return new Snapshot(nodes, edges);
    }

    private RoadmapGraphValidator.GraphShape shapeOf(Snapshot snapshot) {
        List<String> refs = new ArrayList<>();
        Set<String> gates = new HashSet<>();
        Map<String, String> titles = new LinkedHashMap<>();
        String rootRef = null;
        for (SnapshotNode node : snapshot.nodes()) {
            String ref = ref(node.id());
            refs.add(ref);
            titles.put(ref, node.title());
            if (Boolean.TRUE.equals(node.gate())) gates.add(ref);
            if (node.nodeType() == RoadmapNodeType.ROOT) rootRef = ref;
        }
        List<String[]> edges = new ArrayList<>();
        snapshot.edges().forEach(edge -> edges.add(new String[]{ref(edge.sourceId()), ref(edge.targetId())}));
        return new RoadmapGraphValidator.GraphShape(refs, rootRef, gates, edges, titles);
    }

    private SnapshotNode withLink(SnapshotNode node, Long linkedRoadmapId) {
        return new SnapshotNode(node.id(), node.title(), node.description(), node.content(), node.nodeType(),
                node.positionX(), node.positionY(), node.gate(), linkedRoadmapId, node.links());
    }

    private static RoadmapGraphSaveDto.LinkInput linkInput(SnapshotLink link) {
        RoadmapGraphSaveDto.LinkInput input = new RoadmapGraphSaveDto.LinkInput();
        input.setTargetType(link.targetType());
        input.setTargetId(link.targetId());
        input.setUrl(link.url());
        input.setLabel(link.label());
        return input;
    }

    private String write(Snapshot snapshot) {
        return objectMapper.writeValueAsString(snapshot);
    }

    private static String ref(Long id) {
        return "n" + id;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
