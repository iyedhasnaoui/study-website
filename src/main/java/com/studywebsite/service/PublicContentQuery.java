package com.studywebsite.service;

import com.studywebsite.model.ModerationStatus;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import java.util.ArrayList;
import java.util.Locale;
import java.util.Set;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;

public final class PublicContentQuery {
    private PublicContentQuery() {}
    public static PageRequest page(int page, int size) {
        if (page < 0 || page > 100000 || size < 1 || size > 50) {
            throw new IllegalArgumentException("Page must be 0..100000 and size 1..50");
        }
        return PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "id"));
    }
    public static <T> Specification<T> published(String query, Set<Long> tags, String title, String content, Long authorId, boolean includeMine) {
        if (query != null && query.length() > 200 || tags != null && tags.size() > 20) {
            throw new IllegalArgumentException("Search supports at most 200 characters and 20 tags");
        }
        return (root, criteria, cb) -> {
            criteria.distinct(true);
            var predicates = new ArrayList<Predicate>();
            Predicate visible = cb.or(cb.isNull(root.get("moderationStatus")), cb.equal(root.get("moderationStatus"), ModerationStatus.APPROVED));
            if (authorId != null) {
                Predicate owner = cb.equal(root.get("author").get("id"), authorId);
                visible = includeMine ? cb.or(visible, owner) : cb.and(visible, owner);
            }
            predicates.add(visible);
            if (tags != null) for (Long id : tags) {
                var tag = root.join("tags", JoinType.LEFT);
                var parent = tag.join("parent", JoinType.LEFT);
                var grandparent = parent.join("parent", JoinType.LEFT);
                predicates.add(cb.or(cb.equal(tag.get("id"), id), cb.equal(parent.get("id"), id), cb.equal(grandparent.get("id"), id)));
            }
            if (query != null && !query.isBlank()) {
                String pattern = "%" + query.trim().toLowerCase(Locale.ROOT).replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
                Predicate text = cb.or(cb.like(cb.lower(root.get(title)), pattern, '\\'), cb.like(cb.lower(root.get(content)), pattern, '\\'));
                if (tags != null) {
                    var tag = root.join("tags", JoinType.LEFT);
                    text = cb.or(text, cb.like(cb.lower(tag.get("name")), pattern, '\\'), cb.like(cb.lower(tag.get("aliases")), pattern, '\\'));
                }
                predicates.add(text);
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }
    public static <T> Specification<T> faq(String query) {
        if (query != null && query.length() > 200) throw new IllegalArgumentException("Search is too long");
        return (root, criteria, cb) -> {
            Predicate visible = cb.isTrue(root.get("published"));
            if (query == null || query.isBlank()) return visible;
            String pattern = "%" + query.trim().toLowerCase(Locale.ROOT).replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
            return cb.and(visible, cb.or(cb.like(cb.lower(root.get("question")), pattern, '\\'), cb.like(cb.lower(root.get("answer")), pattern, '\\')));
        };
    }
}
