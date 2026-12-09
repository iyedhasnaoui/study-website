package com.studywebsite.dto;

import com.studywebsite.model.TagField;
import com.studywebsite.model.TagStatus;

/** A roadmap tag with what the tag input needs to edit the selection. */
public record RoadmapTagDto(Long id, String name, TagField field, Long parentId, TagStatus status) {
}
