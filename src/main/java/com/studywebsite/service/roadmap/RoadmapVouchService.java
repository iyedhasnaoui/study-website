package com.studywebsite.service.roadmap;

import com.studywebsite.dto.RoadmapNodeVouchDto;
import com.studywebsite.dto.RoadmapVouchRequest;
import com.studywebsite.model.ModerationStatus;
import com.studywebsite.model.RoadmapLinkTarget;
import com.studywebsite.model.Roadmap;
import com.studywebsite.model.RoadmapNode;
import com.studywebsite.model.RoadmapNodeVouch;
import com.studywebsite.model.User;
import com.studywebsite.repository.ForumPostRepository;
import com.studywebsite.repository.ResourceRepository;
import com.studywebsite.repository.RoadmapRepository;
import com.studywebsite.repository.RoadmapNodeRepository;
import com.studywebsite.repository.RoadmapNodeVouchRepository;
import com.studywebsite.repository.UserRepository;
import com.studywebsite.security.AuthenticatedUserPrincipal;
import com.studywebsite.security.AuthorVisibility;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Stream;

/**
 * "Vouched by" on roadmap steps: a member who did the step, optionally with one of their own
 * submissions (forum post, learning material or roadmap).
 * The roadmap's author can add any member (the UI offers this in edit mode only); any other contributor
 * can add themselves. Administrators don't edit vouches: they accept or reject them in the queue.
 * Each vouch is its own entry in the admin queue (area VOUCH), independent of roadmap edits.
 */
@Service
@RequiredArgsConstructor
public class RoadmapVouchService {

    /** Accepted plus pending vouches on one step; keeps a step's list readable and limits spam. */
    public static final int MAX_PER_NODE = 20;
    private static final int MAX_SUBMISSIONS = 30;
    private static final Set<RoadmapLinkTarget> LINKABLE =
            EnumSet.of(RoadmapLinkTarget.FORUM, RoadmapLinkTarget.MATERIAL, RoadmapLinkTarget.ROADMAP);

    private final RoadmapNodeVouchRepository vouches;
    private final RoadmapNodeRepository nodes;
    private final UserRepository users;
    private final ForumPostRepository posts;
    private final ResourceRepository materials;
    private final RoadmapRepository roadmaps;

    /** A member's published submission that a vouch can point at. */
    public record SubmissionOption(RoadmapLinkTarget targetType, Long targetId, String title) {
    }

    private record Submission(RoadmapLinkTarget type, Long id, String title, Long authorId, LocalDateTime createdAt) {
        SubmissionOption option() {
            return new SubmissionOption(type, id, title);
        }
    }

    /** The vouches of these steps the viewer may see, by step id. Steps not saved yet (negative ids) have none. */
    @Transactional(readOnly = true)
    public Map<Long, List<RoadmapNodeVouchDto>> forNodes(Roadmap roadmap, Collection<Long> nodeIds,
                                                         AuthenticatedUserPrincipal viewer) {
        List<Long> saved = nodeIds.stream().filter(id -> id != null && id > 0).toList();
        if (saved.isEmpty()) return Map.of();
        List<RoadmapNodeVouch> found = vouches.findByNode_IdInOrderByCreatedAtAsc(saved).stream()
                .filter(vouch -> visibleTo(vouch, roadmap, viewer))
                .toList();
        if (found.isEmpty()) return Map.of();
        Map<String, Submission> linked = linkedSubmissions(found);
        Map<Long, List<RoadmapNodeVouchDto>> result = new HashMap<>();
        for (RoadmapNodeVouch vouch : found) {
            result.computeIfAbsent(vouch.getNode().getId(), id -> new ArrayList<>())
                    .add(toDto(vouch, roadmap, viewer, linked));
        }
        return result;
    }

    @Transactional
    public RoadmapNodeVouchDto add(Roadmap roadmap, Long nodeId, RoadmapVouchRequest request,
                                   AuthenticatedUserPrincipal actor) {
        if (!actor.canContribute()) {
            throw new RoadmapAccessDeniedException("Your role does not allow vouching for steps");
        }
        requireNotReviewer(roadmap, actor);
        RoadmapNode node = nodes.findById(nodeId)
                .filter(found -> found.getRoadmap() != null && roadmap.getId().equals(found.getRoadmap().getId()))
                .orElseThrow(() -> new EntityNotFoundException("Step not found"));

        User voucher = member(roadmap, request.username(), actor);
        if (Boolean.TRUE.equals(voucher.getBanned())) {
            throw new IllegalArgumentException("This account is not allowed to contribute");
        }

        RoadmapLinkTarget targetType = request.targetType();
        Long targetId = request.targetId();
        if (targetType != null || targetId != null) {
            if (targetType == null || targetId == null || !LINKABLE.contains(targetType)) {
                throw new IllegalArgumentException("A vouch can point at a forum post, learning material or roadmap");
            }
            if (targetType == RoadmapLinkTarget.ROADMAP && targetId.equals(roadmap.getId())) {
                throw new IllegalArgumentException("A vouch cannot point at the roadmap it is on");
            }
            Submission target = find(targetType, targetId).orElse(null);
            if (target == null || !voucher.getId().equals(target.authorId())) {
                throw new IllegalArgumentException("Pick one of " + voucher.getUsername() + "'s published submissions");
            }
        }

        Optional<RoadmapNodeVouch> existing = vouches.findByNode_IdAndVoucher_Id(node.getId(), voucher.getId());
        if (existing.isPresent()) {
            if (existing.get().getStatus() != ModerationStatus.REJECTED) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        voucher.getUsername() + " already vouches for this step");
            }
            // A rejected vouch may be sent again; the new one replaces it.
            vouches.delete(existing.get());
            vouches.flush();
        }
        long open = vouches.findByNode_IdInOrderByCreatedAtAsc(List.of(node.getId())).stream()
                .filter(vouch -> vouch.getStatus() != ModerationStatus.REJECTED).count();
        if (open >= MAX_PER_NODE) {
            throw new IllegalArgumentException("A step can have at most " + MAX_PER_NODE + " people vouching for it");
        }

        RoadmapNodeVouch saved = vouches.save(RoadmapNodeVouch.builder()
                .node(node)
                .voucher(voucher)
                .note(clean(request.note()))
                .targetType(targetType)
                .targetId(targetId)
                .status(ModerationStatus.PENDING)
                .createdById(actor.userId())
                .createdAt(LocalDateTime.now())
                .build());
        return toDto(saved, roadmap, actor, linkedSubmissions(List.of(saved)));
    }

    /** The member, whoever added it and the roadmap's author may take a vouch away (not other administrators). */
    @Transactional
    public void remove(Roadmap roadmap, Long vouchId, AuthenticatedUserPrincipal actor) {
        RoadmapNodeVouch vouch = vouches.findWithNodeById(vouchId)
                .filter(found -> roadmap.getId().equals(found.getNode().getRoadmap().getId()))
                .orElseThrow(() -> new EntityNotFoundException("Vouch not found"));
        if (!canRemove(vouch, roadmap, actor)) {
            throw new RoadmapAccessDeniedException("You cannot remove this vouch");
        }
        vouches.delete(vouch);
    }

    /**
     * A member's published forum posts, learning materials and roadmaps (not this one), newest first, for
     * linking one to a vouch. Empty username: the signed-in member's own. Only editors may look up others.
     */
    @Transactional(readOnly = true)
    public List<SubmissionOption> submissionsOf(Roadmap roadmap, String username, AuthenticatedUserPrincipal actor) {
        requireNotReviewer(roadmap, actor);
        User member = member(roadmap, username, actor);
        Stream<Submission> all = Stream.of(
                posts.findByAuthor_Id(member.getId()).stream().map(post -> submission(RoadmapLinkTarget.FORUM,
                        post.getId(), post.getTitle(), post.getAuthor(), post.getModerationStatus(), post.getCreatedAt())),
                materials.findByAuthor_Id(member.getId()).stream().map(material -> submission(RoadmapLinkTarget.MATERIAL,
                        material.getId(), material.getTitle(), material.getAuthor(), material.getModerationStatus(),
                        material.getCreatedAt())),
                roadmaps.findByAuthor_Id(member.getId()).stream()
                        .filter(other -> !other.getId().equals(roadmap.getId()))
                        .map(other -> submission(RoadmapLinkTarget.ROADMAP, other.getId(), other.getTitle(),
                                other.getAuthor(), other.getModerationStatus(), other.getCreatedAt()))
        ).flatMap(stream -> stream);
        return all.filter(Objects::nonNull)
                .sorted(Comparator.comparing(Submission::createdAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .limit(MAX_SUBMISSIONS)
                .map(Submission::option)
                .toList();
    }

    // --- Admin queue ---------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<RoadmapNodeVouch> pending() {
        return vouches.findByStatusOrderByCreatedAtAsc(ModerationStatus.PENDING);
    }

    /** What the admin review page shows about a pending vouch. */
    public Map<String, Object> reviewDetails(RoadmapNodeVouch vouch) {
        RoadmapNode node = vouch.getNode();
        Roadmap roadmap = node.getRoadmap();
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("version", vouch.getVersion());
        details.put("vouch", true);
        details.put("revisionSubmittedById", vouch.getCreatedById());
        details.put("roadmapId", roadmap.getId());
        details.put("roadmapTitle", roadmap.getTitle());
        details.put("roadmapAuthorId", roadmap.getAuthor() == null ? null : roadmap.getAuthor().getId());
        details.put("roadmapPublished", roadmap.getModerationStatus() == null
                || roadmap.getModerationStatus() == ModerationStatus.APPROVED);
        details.put("nodeId", node.getId());
        details.put("nodeTitle", node.getTitle());
        details.put("voucherId", vouch.getVoucher().getId());
        details.put("voucherUsername", vouch.getVoucher().getUsername());
        details.put("note", vouch.getNote() == null ? "" : vouch.getNote());
        boolean self = vouch.getVoucher().getId().equals(vouch.getCreatedById());
        details.put("addedBySelf", self);
        if (!self) {
            details.put("addedBy", users.findById(vouch.getCreatedById()).map(User::getUsername).orElse(null));
        }
        if (vouch.getTargetType() != null) {
            details.put("targetType", vouch.getTargetType().name());
            details.put("targetId", vouch.getTargetId());
            Submission target = linkedSubmissions(List.of(vouch)).get(key(vouch.getTargetType(), vouch.getTargetId()));
            details.put("targetTitle", target == null ? null : target.title());
        }
        return details;
    }

    public String reviewTitle(RoadmapNodeVouch vouch) {
        return vouch.getVoucher().getUsername() + " vouches for “" + vouch.getNode().getTitle() + "”";
    }

    /**
     * Accept or reject a pending vouch; withdrawing (by whoever added it, or the member) deletes it. Like
     * every queue entry, the people involved cannot decide on it themselves.
     */
    @Transactional
    public void decide(AuthenticatedUserPrincipal actor, Long id, ModerationStatus decision, String note,
                       Long expectedVersion) {
        RoadmapNodeVouch vouch = vouches.findWithNodeById(id)
                .orElseThrow(() -> new EntityNotFoundException("Vouch not found"));
        if (vouch.getStatus() != ModerationStatus.PENDING) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This submission is no longer awaiting review");
        }
        if (expectedVersion == null || expectedVersion != vouch.getVersion()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Vouch changed; reload the moderation queue before reviewing it");
        }
        boolean submitter = actor.userId().equals(vouch.getCreatedById())
                || actor.userId().equals(vouch.getVoucher().getId());
        if (decision == ModerationStatus.WITHDRAWN) {
            if (!submitter) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the submitter can withdraw this submission");
            }
            vouches.delete(vouch);
            return;
        }
        // The roadmap's author gains from a vouch on their roadmap, so they don't decide on it either.
        if (submitter || isAuthor(vouch.getNode().getRoadmap(), actor)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Another administrator must review your submission");
        }
        if (decision != ModerationStatus.APPROVED && decision != ModerationStatus.REJECTED) {
            throw new IllegalArgumentException("A vouch can only be accepted or rejected");
        }
        vouch.setStatus(decision);
        vouch.setDecidedById(actor.userId());
        vouch.setDecidedAt(LocalDateTime.now());
        vouch.setDecisionNote(clean(note));
        vouches.save(vouch);
    }

    // --- Helpers -------------------------------------------------------------------------------------

    private boolean visibleTo(RoadmapNodeVouch vouch, Roadmap roadmap, AuthenticatedUserPrincipal viewer) {
        if (involved(vouch, roadmap, viewer)) return true;
        return vouch.getStatus() == ModerationStatus.APPROVED && AuthorVisibility.isVisible(vouch.getVoucher(), viewer);
    }

    /** Administrators, the member, whoever added it, and (except for rejected ones) the roadmap's author. */
    private boolean involved(RoadmapNodeVouch vouch, Roadmap roadmap, AuthenticatedUserPrincipal viewer) {
        if (viewer == null || viewer.userId() == null) return false;
        if (viewer.isAdmin()) return true;
        if (viewer.userId().equals(vouch.getVoucher().getId()) || viewer.userId().equals(vouch.getCreatedById())) {
            return true;
        }
        return vouch.getStatus() != ModerationStatus.REJECTED && isAuthor(roadmap, viewer);
    }

    private boolean canRemove(RoadmapNodeVouch vouch, Roadmap roadmap, AuthenticatedUserPrincipal viewer) {
        if (viewer == null || viewer.userId() == null) return false;
        return viewer.userId().equals(vouch.getVoucher().getId())
                || viewer.userId().equals(vouch.getCreatedById())
                || (isAuthor(roadmap, viewer) && viewer.canContribute());
    }

    private static boolean isAuthor(Roadmap roadmap, AuthenticatedUserPrincipal viewer) {
        return roadmap.getAuthor() != null && viewer.userId().equals(roadmap.getAuthor().getId());
    }

    private static boolean isEditor(Roadmap roadmap, AuthenticatedUserPrincipal actor) {
        return isAuthor(roadmap, actor) && roadmap.getModerationStatus() != ModerationStatus.REJECTED;
    }

    /** Administrators review vouches in the queue; they edit them only on a roadmap of their own. */
    private static void requireNotReviewer(Roadmap roadmap, AuthenticatedUserPrincipal actor) {
        if (actor.isAdmin() && !isAuthor(roadmap, actor)) {
            throw new RoadmapAccessDeniedException("Administrators review vouches in the admin queue");
        }
    }

    /**
     * Empty username, or the caller's own: the caller. Anyone else only for editors, checked before the
     * lookup so other members cannot probe which usernames exist.
     */
    private User member(Roadmap roadmap, String username, AuthenticatedUserPrincipal actor) {
        User self = users.findById(actor.userId()).orElseThrow(() -> new EntityNotFoundException("User not found"));
        String clean = username == null ? "" : username.strip();
        if (clean.isEmpty() || clean.equalsIgnoreCase(self.getUsername())) return self;
        if (!isEditor(roadmap, actor)) {
            throw new RoadmapAccessDeniedException("Only the roadmap's author can add other people");
        }
        return activeMember(clean);
    }

    private User activeMember(String username) {
        return users.findByUsernameIgnoreCase(username)
                .filter(user -> !Boolean.TRUE.equals(user.getBanned()))
                .orElseThrow(() -> new EntityNotFoundException("No member with the username " + username));
    }

    private static String key(RoadmapLinkTarget type, Long id) {
        return type + ":" + id;
    }

    /** Published (or legacy) content by an author who isn't banned; null otherwise. */
    private static Submission submission(RoadmapLinkTarget type, Long id, String title, User author,
                                         ModerationStatus status, LocalDateTime createdAt) {
        boolean published = status == null || status == ModerationStatus.APPROVED;
        if (!published || author == null || !AuthorVisibility.isVisible(author, null)) return null;
        return new Submission(type, id, title, author.getId(), createdAt);
    }

    private Optional<Submission> find(RoadmapLinkTarget type, Long id) {
        return Optional.ofNullable(switch (type) {
            case FORUM -> posts.findById(id).map(post -> submission(type, id, post.getTitle(), post.getAuthor(),
                    post.getModerationStatus(), post.getCreatedAt())).orElse(null);
            case MATERIAL -> materials.findById(id).map(material -> submission(type, id, material.getTitle(),
                    material.getAuthor(), material.getModerationStatus(), material.getCreatedAt())).orElse(null);
            case ROADMAP -> roadmaps.findById(id).map(other -> submission(type, id, other.getTitle(), other.getAuthor(),
                    other.getModerationStatus(), other.getCreatedAt())).orElse(null);
            case FAQ -> null;
        });
    }

    /** The linked submissions that are still public and by their voucher, by {@link #key}. */
    private Map<String, Submission> linkedSubmissions(List<RoadmapNodeVouch> list) {
        Map<String, Submission> result = new HashMap<>();
        for (RoadmapNodeVouch vouch : list) {
            if (vouch.getTargetType() == null || vouch.getTargetId() == null) continue;
            String key = key(vouch.getTargetType(), vouch.getTargetId());
            if (result.containsKey(key)) continue;
            find(vouch.getTargetType(), vouch.getTargetId())
                    .filter(target -> target.authorId().equals(vouch.getVoucher().getId()))
                    .ifPresent(target -> result.put(key, target));
        }
        return result;
    }

    private RoadmapNodeVouchDto toDto(RoadmapNodeVouch vouch, Roadmap roadmap, AuthenticatedUserPrincipal viewer,
                                      Map<String, Submission> linked) {
        Submission target = vouch.getTargetType() == null ? null
                : linked.get(key(vouch.getTargetType(), vouch.getTargetId()));
        boolean involved = involved(vouch, roadmap, viewer);
        // The decision note is meant for the people who sent the vouch, not for every reader.
        String decisionNote = involved && vouch.getStatus() == ModerationStatus.REJECTED ? vouch.getDecisionNote() : null;
        return new RoadmapNodeVouchDto(vouch.getId(), vouch.getVoucher().getId(), vouch.getVoucher().getUsername(),
                vouch.getNote(), target == null ? null : target.type(), target == null ? null : target.id(),
                target == null ? null : target.title(),
                vouch.getStatus(), decisionNote, canRemove(vouch, roadmap, viewer));
    }

    private static String clean(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
