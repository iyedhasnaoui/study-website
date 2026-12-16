package com.studywebsite.service.vote;

import com.studywebsite.model.ContentVote;
import com.studywebsite.model.ForumPost;
import com.studywebsite.model.ForumReply;
import com.studywebsite.model.ModerationStatus;
import com.studywebsite.model.User;
import com.studywebsite.model.VoteTarget;
import com.studywebsite.repository.ContentVoteRepository;
import com.studywebsite.repository.ForumPostRepository;
import com.studywebsite.repository.ForumReplyRepository;
import com.studywebsite.repository.ResourceRepository;
import com.studywebsite.repository.RoadmapRepository;
import com.studywebsite.repository.UserRepository;
import com.studywebsite.security.AuthenticatedUserPrincipal;
import com.studywebsite.security.AuthorVisibility;
import com.studywebsite.security.WriteRateLimiter;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Upvotes (Step 17). Signed-in members of any role give one upvote per item and can take it back. Only
 * published (approved) content by a member who is not banned can be upvoted, and never one's own.
 * Votes belong to the item: an approved edit keeps them, deleting the item removes them.
 */
@Service
@RequiredArgsConstructor
public class VoteService {

    /** Ids per query, well below the bind-parameter limits of the databases in use. */
    private static final int CHUNK = 500;

    public record Tally(long upvotes, boolean upvoted) {
        public static final Tally NONE = new Tally(0, false);
    }

    private final ContentVoteRepository votes;
    private final ForumPostRepository posts;
    private final ForumReplyRepository replies;
    private final ResourceRepository materials;
    private final RoadmapRepository roadmaps;
    private final UserRepository users;
    private final WriteRateLimiter rateLimiter;
    private final PlatformTransactionManager transactionManager;

    /** Counts (and whether {@code viewer} voted) for the given items; every id gets an entry. */
    public Map<Long, Tally> tallies(VoteTarget type, Collection<Long> ids, AuthenticatedUserPrincipal viewer) {
        Set<Long> wanted = new LinkedHashSet<>();
        for (Long id : ids) if (id != null) wanted.add(id);
        Map<Long, Tally> result = new HashMap<>();
        if (wanted.isEmpty()) return result;
        Map<Long, Long> counts = new HashMap<>();
        Set<Long> mine = new HashSet<>();
        for (List<Long> chunk : chunks(wanted)) {
            for (Object[] row : votes.countByTargets(type, chunk)) {
                counts.put((Long) row[0], ((Number) row[1]).longValue());
            }
            if (viewer != null && viewer.userId() != null) {
                mine.addAll(votes.findVotedTargets(viewer.userId(), type, chunk));
            }
        }
        for (Long id : wanted) result.put(id, new Tally(counts.getOrDefault(id, 0L), mine.contains(id)));
        return result;
    }

    public Tally tally(VoteTarget type, Long id, AuthenticatedUserPrincipal viewer) {
        return tallies(type, List.of(id), viewer).getOrDefault(id, Tally.NONE);
    }

    /** Adds the member's upvote; voting twice changes nothing. */
    public Tally upvote(VoteTarget type, Long id, AuthenticatedUserPrincipal principal) {
        rateLimiter.check(WriteRateLimiter.Action.VOTE, principal.userId());
        try {
            new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                Long authorId = requireVotable(type, id);
                if (Objects.equals(authorId, principal.userId())) {
                    throw new VoteRefusedException("You can't upvote your own " + type.noun() + ".");
                }
                if (votes.existsByUser_IdAndTargetTypeAndTargetId(principal.userId(), type, id)) return;
                User voter = users.findById(principal.userId())
                        .orElseThrow(() -> new EntityNotFoundException("User not found"));
                votes.saveAndFlush(ContentVote.builder().user(voter).targetType(type).targetId(id)
                        .createdAt(LocalDateTime.now()).build());
            });
        } catch (DataIntegrityViolationException alreadyVoted) {
            // A second request of the same member won the race: the vote is there either way.
        }
        return tally(type, id, principal);
    }

    /** Takes the member's upvote back (also on content that is no longer public); without one, nothing happens. */
    public Tally removeUpvote(VoteTarget type, Long id, AuthenticatedUserPrincipal principal) {
        rateLimiter.check(WriteRateLimiter.Action.VOTE, principal.userId());
        votes.deleteVote(principal.userId(), type, id);
        return tally(type, id, principal);
    }

    /** Removes the votes of deleted items. */
    public void forget(VoteTarget type, Collection<Long> ids) {
        Set<Long> wanted = new LinkedHashSet<>();
        for (Long id : ids) if (id != null) wanted.add(id);
        for (List<Long> chunk : chunks(wanted)) votes.deleteByTargets(type, chunk);
    }

    /** The author's id of a published item that may be upvoted; anything else reads as not found. */
    private Long requireVotable(VoteTarget type, Long id) {
        return switch (type) {
            case FORUM_POST -> {
                ForumPost post = posts.findById(id).orElseThrow(() -> notFound(type));
                if (!publicPost(post)) throw notFound(type);
                yield post.getAuthor().getId();
            }
            case FORUM_REPLY -> {
                ForumReply reply = replies.findById(id).orElseThrow(() -> notFound(type));
                if (reply.getPost() == null || !publicPost(reply.getPost()) || !publicAuthor(reply.getAuthor())) {
                    throw notFound(type);
                }
                yield reply.getAuthor().getId();
            }
            case MATERIAL -> materials.findById(id)
                    .filter(material -> published(material.getModerationStatus()) && publicAuthor(material.getAuthor()))
                    .map(material -> material.getAuthor().getId())
                    .orElseThrow(() -> notFound(type));
            case ROADMAP -> roadmaps.findById(id)
                    .filter(roadmap -> published(roadmap.getModerationStatus()) && publicAuthor(roadmap.getAuthor()))
                    .map(roadmap -> roadmap.getAuthor().getId())
                    .orElseThrow(() -> notFound(type));
        };
    }

    private static boolean publicPost(ForumPost post) {
        return published(post.getModerationStatus()) && publicAuthor(post.getAuthor());
    }

    /** Content of a banned (deleted) member is hidden from readers, so it can't be voted on either. */
    private static boolean publicAuthor(User author) {
        return author != null && AuthorVisibility.isVisible(author, null);
    }

    /** Legacy rows without a status count as published, as everywhere else. */
    public static boolean published(ModerationStatus status) {
        return status == null || status == ModerationStatus.APPROVED;
    }

    private static EntityNotFoundException notFound(VoteTarget type) {
        String noun = type.noun();
        return new EntityNotFoundException(Character.toUpperCase(noun.charAt(0)) + noun.substring(1) + " not found");
    }

    private static List<List<Long>> chunks(Collection<Long> ids) {
        List<Long> all = new ArrayList<>(ids);
        List<List<Long>> chunks = new ArrayList<>();
        for (int from = 0; from < all.size(); from += CHUNK) {
            chunks.add(all.subList(from, Math.min(all.size(), from + CHUNK)));
        }
        return chunks;
    }
}
