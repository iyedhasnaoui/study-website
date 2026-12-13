package com.studywebsite.service.roadmap;

import com.studywebsite.dto.RoadmapGraphSaveDto;
import com.studywebsite.model.ModerationStatus;
import com.studywebsite.model.Roadmap;
import com.studywebsite.model.RoadmapEdge;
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

    @PersistenceContext
    private EntityManager entityManager;

    public record Snapshot(List<SnapshotNode> nodes, List<SnapshotEdge> edges) {
    }

    public record SnapshotNode(Long id, String title, String description, String content,
                               RoadmapNodeType nodeType, Double positionX, Double positionY,
                               Boolean gate, Long linkedRoadmapId) {
    }

    public record SnapshotEdge(Long sourceId, Long targetId) {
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
                    previous == null ? null : previous.linkedRoadmapId()));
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
                        node.getLinkedRoadmapId()))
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
                node.positionX(), node.positionY(), node.gate(), linkedRoadmapId);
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
