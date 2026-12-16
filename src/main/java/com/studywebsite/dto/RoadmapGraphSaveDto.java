package com.studywebsite.dto;

import com.studywebsite.model.RoadmapLinkTarget;
import com.studywebsite.model.RoadmapNodeLink;
import com.studywebsite.model.RoadmapNodeType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

/**
 * Full replacement of a roadmap's graph. Nodes and edges absent from the payload are deleted.
 * Nodes carry a client-side {@code ref} so edges can point at nodes that do not have a database id yet.
 */
@Data
@NoArgsConstructor
public class RoadmapGraphSaveDto {

    @Valid
    private List<NodeInput> nodes = new ArrayList<>();

    @Valid
    private List<EdgeInput> edges = new ArrayList<>();

    @Data
    @NoArgsConstructor
    public static class NodeInput {

        /** Existing node id, or null for a node created in this editing session. */
        private Long id;

        /** Stable client-side identifier used by {@link EdgeInput} to reference this node. */
        @NotBlank
        private String ref;

        @NotBlank
        @Size(max = 200)
        private String title;

        @Size(max = 255, message = "Node subtitles can be at most 255 characters")
        private String description;

        @Size(max = 100000)
        private String content;

        private RoadmapNodeType nodeType;

        @NotNull
        private Double positionX;

        @NotNull
        private Double positionY;

        private Boolean gate;

        private Long linkedRoadmapId;

        /** Replaces the step's links. Null keeps none. */
        @Valid
        @Size(max = RoadmapNodeLink.MAX_PER_NODE, message = "A step can have at most 10 links")
        private List<LinkInput> links = new ArrayList<>();
    }

    /** Either an inside link ({@code targetType} + {@code targetId}) or an outside link ({@code url}, optional label). */
    @Data
    @NoArgsConstructor
    public static class LinkInput {

        private RoadmapLinkTarget targetType;

        private Long targetId;

        @Size(max = RoadmapNodeLink.MAX_URL, message = "Links can be at most 2000 characters")
        private String url;

        @Size(max = RoadmapNodeLink.MAX_LABEL, message = "Link labels can be at most 120 characters")
        private String label;
    }

    @Data
    @NoArgsConstructor
    public static class EdgeInput {

        private Long id;

        @NotBlank
        private String sourceRef;

        @NotBlank
        private String targetRef;
    }
}
