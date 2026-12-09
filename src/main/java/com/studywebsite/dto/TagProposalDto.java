package com.studywebsite.dto;

import com.studywebsite.model.TagField;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class TagProposalDto {
    @NotBlank
    @Size(max = 120)
    private String name;

    @NotNull
    private TagField field;

    private Long parentId;

    /** The proposed tag type; the field's default type when absent. */
    private Long typeId;

    /** For a proposed institution: its 1-based position among the content's institutions (1 = home). */
    private Integer institutionPosition;
}
