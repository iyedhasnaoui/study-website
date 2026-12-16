package com.studywebsite.controller;

import com.studywebsite.dto.RoadmapEdgeResponseDto;
import com.studywebsite.dto.RoadmapGraphResponseDto;
import com.studywebsite.dto.RoadmapNodeResponseDto;
import com.studywebsite.dto.RoadmapResponseDto;
import com.studywebsite.dto.RoadmapTagDto;
import com.studywebsite.model.ModerationStatus;
import com.studywebsite.model.Roadmap;
import com.studywebsite.model.RoadmapEdge;
import com.studywebsite.model.RoadmapNode;
import com.studywebsite.model.ZitounaTag;
import com.studywebsite.dto.RoadmapNodeLinkDto;
import com.studywebsite.model.RoadmapNodeLink;
import com.studywebsite.security.CurrentUser;
import com.studywebsite.service.roadmap.RoadmapLinkService;
import com.studywebsite.service.roadmap.RoadmapVouchService;
import com.studywebsite.dto.RoadmapNodeVouchDto;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class RoadmapMapper {

    private final RoadmapLinkService linkService;
    private final RoadmapVouchService vouchService;

    public RoadmapNodeResponseDto toNodeDto(RoadmapNode node) {
        return toNodeDto(node, resolveLinks(List.of(node)), Map.of());
    }

    /** Current titles of the steps' inside links, as the current viewer may see them. */
    private Map<String, RoadmapLinkService.Resolution> resolveLinks(List<RoadmapNode> nodes) {
        List<RoadmapNodeLink> links = nodes.stream()
                .flatMap(node -> node.getLinks() == null ? java.util.stream.Stream.empty() : node.getLinks().stream())
                .toList();
        if (links.isEmpty()) return Map.of();
        return linkService.resolve(links, CurrentUser.find().orElse(null));
    }

    private List<RoadmapNodeResponseDto> toNodeDtos(Roadmap roadmap, List<RoadmapNode> nodes) {
        Map<String, RoadmapLinkService.Resolution> resolved = resolveLinks(nodes);
        // Steps of a pending revision keep their ids, so their vouches show; new steps have none yet.
        Map<Long, List<RoadmapNodeVouchDto>> vouches = vouchService.forNodes(roadmap,
                nodes.stream().map(RoadmapNode::getId).toList(), CurrentUser.find().orElse(null));
        return nodes.stream().map(node -> toNodeDto(node, resolved, vouches)).toList();
    }

    private RoadmapNodeResponseDto toNodeDto(RoadmapNode node, Map<String, RoadmapLinkService.Resolution> resolved,
                                             Map<Long, List<RoadmapNodeVouchDto>> vouches) {
        List<RoadmapNodeLinkDto> links = node.getLinks() == null ? List.of() : node.getLinks().stream()
                .map(link -> {
                    RoadmapLinkService.Resolution resolution = RoadmapLinkService.resolutionOf(resolved, link);
                    return new RoadmapNodeLinkDto(link.getTargetType(), link.getTargetId(), link.getUrl(),
                            link.getLabel(), resolution.title(), resolution.available());
                })
                .toList();
        return RoadmapNodeResponseDto.builder()
                .id(node.getId())
                .roadmapId(node.getRoadmap() != null ? node.getRoadmap().getId() : null)
                .title(node.getTitle())
                .description(node.getDescription())
                .content(node.getContent())
                .nodeType(node.getNodeType())
                .positionX(node.getPositionX())
                .positionY(node.getPositionY())
                .gate(node.getGate())
                .linkedRoadmapId(node.getLinkedRoadmapId())
                .links(links)
                .vouches(vouches.getOrDefault(node.getId(), List.of()))
                .build();
    }

    public RoadmapEdgeResponseDto toEdgeDto(RoadmapEdge edge) {
        return RoadmapEdgeResponseDto.builder()
                .id(edge.getId())
                .roadmapId(edge.getRoadmap() != null ? edge.getRoadmap().getId() : null)
                .sourceNodeId(edge.getSourceNode() != null ? edge.getSourceNode().getId() : null)
                .targetNodeId(edge.getTargetNode() != null ? edge.getTargetNode().getId() : null)
                .build();
    }

    public RoadmapResponseDto toRoadmapDto(Roadmap roadmap, List<RoadmapNode> nodes, List<RoadmapEdge> edges) {
        return RoadmapResponseDto.builder()
                .id(roadmap.getId())
                .authorId(roadmap.getAuthor() != null ? roadmap.getAuthor().getId() : null)
                .authorUsername(roadmap.getAuthor() != null ? roadmap.getAuthor().getUsername() : null)
                .title(roadmap.getTitle())
                .description(roadmap.getDescription())
                .createdAt(roadmap.getCreatedAt())
                .updatedAt(roadmap.publicUpdatedAt())
                .nodes(toNodeDtos(roadmap, nodes))
                .edges(edges.stream().map(this::toEdgeDto).toList())
                .tags(tagNames(roadmap))
                .tagItems(tagItems(roadmap))
                .institutionOrder(institutionOrder(roadmap))
                .moderationStatus(roadmap.getModerationStatus() == null
                        ? ModerationStatus.APPROVED
                        : roadmap.getModerationStatus())
                .moderationNote(roadmap.getModerationNote())
                .build();
    }

    private List<String> tagNames(Roadmap roadmap) {
        return roadmap.getTags() == null ? List.of() : roadmap.getTags().stream()
                .map(ZitounaTag::getName)
                .sorted()
                .toList();
    }

    private List<Long> institutionOrder(Roadmap roadmap) {
        return roadmap.getInstitutionOrder() == null ? List.of()
                : roadmap.getInstitutionOrder().stream().map(ZitounaTag::getId).toList();
    }

    private List<RoadmapTagDto> tagItems(Roadmap roadmap) {
        return RoadmapTagDto.listOf(roadmap.getTags());
    }

    public RoadmapGraphResponseDto toGraphDto(
            Roadmap roadmap,
            List<RoadmapNode> nodes,
            List<RoadmapEdge> edges,
            List<String> advisories) {

        return RoadmapGraphResponseDto.builder()
                .roadmapId(roadmap.getId())
                .title(roadmap.getTitle())
                .description(roadmap.getDescription())
                .authorId(roadmap.getAuthor() != null ? roadmap.getAuthor().getId() : null)
                .authorUsername(roadmap.getAuthor() != null ? roadmap.getAuthor().getUsername() : null)
                .createdAt(roadmap.getCreatedAt())
                .updatedAt(roadmap.publicUpdatedAt())
                .moderationStatus(roadmap.getModerationStatus())
                .moderationNote(roadmap.getModerationNote())
                .nodes(toNodeDtos(roadmap, nodes))
                .edges(edges.stream().map(this::toEdgeDto).toList())
                .advisories(advisories)
                .tags(tagNames(roadmap))
                .tagItems(tagItems(roadmap))
                .institutionOrder(institutionOrder(roadmap))
                .build();
    }
}
