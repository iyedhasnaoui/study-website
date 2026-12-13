package com.studywebsite.dto;

import com.studywebsite.model.TagField;
import com.studywebsite.model.TagStatus;
import com.studywebsite.model.ZitounaTag;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;

/** A content tag with what the tag input needs to edit the selection. */
public record RoadmapTagDto(Long id, String name, TagField field, Long parentId, TagStatus status, String type) {

    /** The tags sorted by name, ready for an edit form. */
    public static List<RoadmapTagDto> listOf(Collection<ZitounaTag> tags) {
        return tags == null ? List.of() : tags.stream()
                .sorted(Comparator.comparing(ZitounaTag::getName))
                .map(tag -> new RoadmapTagDto(
                        tag.getId(),
                        tag.getName(),
                        tag.getType().getField(),
                        tag.getParent() == null ? null : tag.getParent().getId(),
                        tag.getStatus(),
                        tag.getType().getName()))
                .toList();
    }
}
