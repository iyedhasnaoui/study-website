package com.studywebsite.service.roadmap;

import com.studywebsite.dto.RoadmapGraphSaveDto;
import com.studywebsite.dto.RoadmapNodeLinkDto;
import com.studywebsite.model.ModerationStatus;
import com.studywebsite.model.RoadmapLinkTarget;
import com.studywebsite.model.RoadmapNodeLink;
import com.studywebsite.model.User;
import com.studywebsite.repository.FaqEntryRepository;
import com.studywebsite.repository.ForumPostRepository;
import com.studywebsite.repository.ResourceRepository;
import com.studywebsite.repository.RoadmapRepository;
import com.studywebsite.security.AuthenticatedUserPrincipal;
import com.studywebsite.security.AuthorVisibility;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Links on roadmap steps. Inside links point at site content by id and are checked when they are added;
 * their titles are looked up when the roadmap is read, so a deleted or hidden target reads as removed
 * instead of breaking the roadmap. Outside links must be http(s).
 */
@Service
@RequiredArgsConstructor
public class RoadmapLinkService {

    private final ForumPostRepository forumPosts;
    private final ResourceRepository materials;
    private final FaqEntryRepository faqEntries;
    private final RoadmapRepository roadmaps;

    /** The current title of an inside link's target; {@code available} is false when it is gone or not public. */
    public record Resolution(String title, boolean available) {
    }

    private static final Resolution REMOVED = new Resolution(null, false);

    public static String key(RoadmapLinkTarget type, Long id) {
        return type + ":" + id;
    }

    /**
     * Checks one step's links and returns them cleaned: trimmed, duplicates dropped, outside links
     * limited to http(s). Throws with a message naming the step when a link is malformed.
     */
    public static List<RoadmapNodeLink> normalize(List<RoadmapGraphSaveDto.LinkInput> inputs, String stepTitle) {
        String step = "\"" + (stepTitle == null ? "" : stepTitle.trim()) + "\"";
        return normalize(inputs, "A step can have at most " + RoadmapNodeLink.MAX_PER_NODE + " links: " + step + ".",
                step, InvalidRoadmapGraphException::new);
    }

    /** The same checks for a forum post's links; problems are reported with {@code problem}. */
    public static List<RoadmapNodeLink> normalizeForPost(List<RoadmapGraphSaveDto.LinkInput> inputs,
                                                         Function<String, ? extends RuntimeException> problem) {
        return normalize(inputs, "A post can have at most " + RoadmapNodeLink.MAX_PER_NODE + " links.",
                "this post", problem);
    }

    private static List<RoadmapNodeLink> normalize(List<RoadmapGraphSaveDto.LinkInput> inputs, String tooMany,
                                                   String where, Function<String, ? extends RuntimeException> problem) {
        if (inputs == null || inputs.isEmpty()) return new ArrayList<>();
        if (inputs.size() > RoadmapNodeLink.MAX_PER_NODE) {
            throw problem.apply(tooMany);
        }

        List<RoadmapNodeLink> links = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (RoadmapGraphSaveDto.LinkInput input : inputs) {
            if (input == null) continue;
            if (input.getTargetType() != null) {
                if (input.getTargetId() == null) {
                    throw problem.apply("A link on " + where + " does not say what it points at.");
                }
                if (seen.add(key(input.getTargetType(), input.getTargetId()))) {
                    links.add(new RoadmapNodeLink(input.getTargetType(), input.getTargetId(), null, null));
                }
                continue;
            }

            String url = trimToNull(input.getUrl());
            if (url == null) {
                throw problem.apply("A link on " + where + " has no address.");
            }
            if (url.length() > RoadmapNodeLink.MAX_URL || !isWebAddress(url)) {
                throw problem.apply(
                        "Links must be web addresses starting with http:// or https://. Check the link on " + where + ".");
            }
            String label = trimToNull(input.getLabel());
            if (label != null && label.length() > RoadmapNodeLink.MAX_LABEL) {
                throw problem.apply(
                        "Link labels can be at most " + RoadmapNodeLink.MAX_LABEL + " characters: " + where + ".");
            }
            if (seen.add("URL:" + url)) {
                links.add(new RoadmapNodeLink(null, null, url, label));
            }
        }
        return links;
    }

    static boolean isWebAddress(String url) {
        try {
            URI uri = new URI(url);
            String scheme = uri.getScheme();
            String host = uri.getHost();
            return scheme != null
                    && (scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))
                    && host != null && !host.isBlank();
        } catch (URISyntaxException e) {
            return false;
        }
    }

    /**
     * Inside links added in this save must point at content that exists and is public (and not at this
     * roadmap itself). Links a step already had stay as they are, even when their target was removed
     * since: they read as "Content removed" until an editor takes them out.
     */
    @Transactional(readOnly = true)
    public void checkNewTargets(Long roadmapId, RoadmapGraphSaveDto payload,
                                Map<Long, List<RoadmapNodeLink>> currentLinksByNode,
                                AuthenticatedUserPrincipal principal) {
        List<RoadmapNodeLink> added = new ArrayList<>();
        for (RoadmapGraphSaveDto.NodeInput node : payload.getNodes()) {
            Set<String> existing = currentLinksByNode.getOrDefault(node.getId(), List.of()).stream()
                    .filter(RoadmapNodeLink::isInternal)
                    .map(link -> key(link.getTargetType(), link.getTargetId()))
                    .collect(Collectors.toSet());
            for (RoadmapNodeLink link : normalize(node.getLinks(), node.getTitle())) {
                if (!link.isInternal() || existing.contains(key(link.getTargetType(), link.getTargetId()))) continue;
                if (link.getTargetType() == RoadmapLinkTarget.ROADMAP && link.getTargetId().equals(roadmapId)) {
                    throw new InvalidRoadmapGraphException(
                            "A step cannot link to its own roadmap: \"" + node.getTitle().trim() + "\".");
                }
                added.add(link);
            }
        }
        requirePublished(added, principal, InvalidRoadmapGraphException::new);
    }

    /**
     * A forum post's inside links that it did not have before must point at published content, and not at
     * the post itself ({@code postId} is null for a new post). Links it already had stay, even when removed since.
     */
    @Transactional(readOnly = true)
    public void checkNewPostTargets(Long postId, List<RoadmapNodeLink> links, Collection<RoadmapNodeLink> current,
                                    AuthenticatedUserPrincipal principal,
                                    Function<String, ? extends RuntimeException> problem) {
        Set<String> existing = current == null ? Set.of() : current.stream()
                .filter(RoadmapNodeLink::isInternal)
                .map(link -> key(link.getTargetType(), link.getTargetId()))
                .collect(Collectors.toSet());
        List<RoadmapNodeLink> added = new ArrayList<>();
        for (RoadmapNodeLink link : links) {
            if (!link.isInternal() || existing.contains(key(link.getTargetType(), link.getTargetId()))) continue;
            if (link.getTargetType() == RoadmapLinkTarget.FORUM && link.getTargetId().equals(postId)) {
                throw problem.apply("A post cannot link to itself.");
            }
            added.add(link);
        }
        requirePublished(added, principal, problem);
    }

    private void requirePublished(List<RoadmapNodeLink> added, AuthenticatedUserPrincipal principal,
                                  Function<String, ? extends RuntimeException> problem) {
        if (added.isEmpty()) return;
        Map<String, Resolution> resolved = resolve(added, principal);
        for (RoadmapNodeLink link : added) {
            if (!resolved.getOrDefault(key(link.getTargetType(), link.getTargetId()), REMOVED).available()) {
                throw problem.apply(
                        "Links can only point at published content. This " + typeName(link.getTargetType())
                                + " is not published or no longer exists (#" + link.getTargetId() + ").");
            }
        }
    }

    /** Links as readers get them, with the targets' current titles from {@code resolved}. */
    public static List<RoadmapNodeLinkDto> toDtos(List<RoadmapNodeLink> links, Map<String, Resolution> resolved) {
        if (links == null || links.isEmpty()) return List.of();
        return links.stream()
                .map(link -> {
                    Resolution resolution = resolutionOf(resolved, link);
                    return new RoadmapNodeLinkDto(link.getTargetType(), link.getTargetId(), link.getUrl(),
                            link.getLabel(), resolution.title(), resolution.available());
                })
                .toList();
    }

    /** Current titles of the inside links' targets, keyed by {@link #key}; only what the viewer may see is available. */
    @Transactional(readOnly = true)
    public Map<String, Resolution> resolve(Collection<RoadmapNodeLink> links, AuthenticatedUserPrincipal principal) {
        Map<RoadmapLinkTarget, Set<Long>> ids = new EnumMap<>(RoadmapLinkTarget.class);
        for (RoadmapNodeLink link : links) {
            if (link != null && link.isInternal() && link.getTargetId() != null) {
                ids.computeIfAbsent(link.getTargetType(), type -> new LinkedHashSet<>()).add(link.getTargetId());
            }
        }
        Map<String, Resolution> result = new HashMap<>();
        if (ids.isEmpty()) return result;

        // Inside links only show published content, even to the target's own author.
        forumPosts.findAllById(ids.getOrDefault(RoadmapLinkTarget.FORUM, Set.of())).forEach(post ->
                result.put(key(RoadmapLinkTarget.FORUM, post.getId()),
                        resolution(post.getTitle(), post.getModerationStatus(), post.getAuthor(), principal)));
        materials.findAllById(ids.getOrDefault(RoadmapLinkTarget.MATERIAL, Set.of())).forEach(material ->
                result.put(key(RoadmapLinkTarget.MATERIAL, material.getId()),
                        resolution(material.getTitle(), material.getModerationStatus(), material.getAuthor(), principal)));
        roadmaps.findAllById(ids.getOrDefault(RoadmapLinkTarget.ROADMAP, Set.of())).forEach(roadmap ->
                result.put(key(RoadmapLinkTarget.ROADMAP, roadmap.getId()),
                        resolution(roadmap.getTitle(), roadmap.getModerationStatus(), roadmap.getAuthor(), principal)));
        faqEntries.findAllById(ids.getOrDefault(RoadmapLinkTarget.FAQ, Set.of())).forEach(entry ->
                result.put(key(RoadmapLinkTarget.FAQ, entry.getId()),
                        Boolean.TRUE.equals(entry.getPublished()) ? new Resolution(entry.getQuestion(), true) : REMOVED));
        return result;
    }

    public static Resolution resolutionOf(Map<String, Resolution> resolved, RoadmapNodeLink link) {
        if (!link.isInternal()) return new Resolution(null, true);
        return resolved.getOrDefault(key(link.getTargetType(), link.getTargetId()), REMOVED);
    }

    /** One line per link, for the admin review diff: "Forum post: Title", "Label (https://…)", "Material #4 (removed)". */
    public static String describe(List<RoadmapNodeLink> links, Map<String, Resolution> resolved) {
        if (links == null || links.isEmpty()) return null;
        List<String> lines = new ArrayList<>();
        for (RoadmapNodeLink link : links) {
            if (link.isInternal()) {
                Resolution resolution = resolutionOf(resolved, link);
                String type = typeName(link.getTargetType());
                String capitalised = type.substring(0, 1).toUpperCase(Locale.ROOT) + type.substring(1);
                lines.add(resolution.available()
                        ? capitalised + ": " + resolution.title()
                        : capitalised + " #" + link.getTargetId() + " (removed)");
            } else {
                lines.add(link.getLabel() == null ? link.getUrl() : link.getLabel() + " (" + link.getUrl() + ")");
            }
        }
        return String.join("\n", lines);
    }

    private static Resolution resolution(String title, ModerationStatus status, User author,
                                         AuthenticatedUserPrincipal principal) {
        boolean published = status == null || status == ModerationStatus.APPROVED;
        // Banned authors' content is hidden from everyone but administrators, like in the feeds.
        return published && AuthorVisibility.isVisible(author, principal) ? new Resolution(title, true) : REMOVED;
    }

    private static String typeName(RoadmapLinkTarget type) {
        return switch (type) {
            case FORUM -> "forum post";
            case MATERIAL -> "learning material";
            case FAQ -> "FAQ entry";
            case ROADMAP -> "roadmap";
        };
    }

    private static String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
