package com.studywebsite.dto;

import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ForumPostUpdateDto {

    @Size(min = 5, max = 150)
    private String title;

    @Size(max = 10000)
    private String content;

    @Size(max = TagSelectionDto.MAX_TAGS)
    private List<@Size(max = 120) String> tags;
}

