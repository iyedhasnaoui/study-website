package com.studywebsite.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import jakarta.validation.Valid;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ForumPostCreateDto {

    @NotBlank
    @Size(min = 5, max = 150)
    private String title;

    @Size(max = 10000)
    private String content;

    @Size(max = TagSelectionDto.MAX_TAGS)
    private List<@Size(max = 120) String> tags;

    @Valid
    private TagSelectionDto tagSelection;

    /** Links to site content and web pages, at most 10. */
    private List<RoadmapGraphSaveDto.@Valid LinkInput> links;
}

