package com.studywebsite.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
public class RoadmapCreateDto {

    @NotBlank
    @Size(max = 200)
    private String title;

    @Size(max = 100000, message = "Description can be at most 100,000 characters")
    private String description;

    @Valid
    private TagSelectionDto tagSelection;
}
