package com.studywebsite.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class TagSelectionDto {
    /** Upper bound on tags attached to one contribution, across every list below plus legacy names. */
    public static final int MAX_TAGS = 64;

    private Long homeInstitutionId;
    private Long partnerInstitutionId;

    @Size(max = MAX_TAGS)
    @Builder.Default
    private List<Long> institutionIds = new ArrayList<>();

    @Size(max = MAX_TAGS)
    @Builder.Default
    private List<Long> programIds = new ArrayList<>();

    @Size(max = MAX_TAGS)
    @Builder.Default
    private List<Long> topicIds = new ArrayList<>();

    @Size(max = MAX_TAGS)
    @Builder.Default
    private List<Long> subtopicIds = new ArrayList<>();

    @Size(max = 20)
    @Builder.Default
    private List<@Valid TagProposalDto> proposals = new ArrayList<>();
}
