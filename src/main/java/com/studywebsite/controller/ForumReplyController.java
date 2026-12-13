package com.studywebsite.controller;

import com.studywebsite.dto.ForumReplyCreateDto;
import com.studywebsite.dto.ForumAttachmentResponseDto;
import com.studywebsite.dto.ForumReplyResponseDto;
import com.studywebsite.dto.ForumReplyUpdateDto;
import com.studywebsite.model.ForumReply;
import com.studywebsite.model.ModerationStatus;
import com.studywebsite.model.User;
import com.studywebsite.security.AuthenticatedUserPrincipal;
import com.studywebsite.service.ForumReplyService;
import com.studywebsite.service.ForumPostService;
import com.studywebsite.service.media.ForumAttachmentService;
import com.studywebsite.service.media.InvalidForumContributionException;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.net.URI;
import java.util.List;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/forum/posts/{postId}/replies")
@RequiredArgsConstructor
public class ForumReplyController {

    private final ForumReplyService forumReplyService;
    private final ForumAttachmentService forumAttachmentService;
    private final ForumPostService forumPostService;
    private final com.studywebsite.security.RequestLimits writeLimits = new com.studywebsite.security.RequestLimits();

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @org.springframework.transaction.annotation.Transactional
    public ResponseEntity<ForumReplyResponseDto> createReply(
            @PathVariable Long postId,
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @Valid @RequestBody ForumReplyCreateDto dto) {

        requireTextOrFiles(dto.getContent(), List.of());
        return createReply(postId, principal.userId(), dto, List.of());
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @org.springframework.transaction.annotation.Transactional
    public ResponseEntity<ForumReplyResponseDto> createReplyWithMedia(
            @PathVariable Long postId,
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @Valid @RequestPart("payload") ForumReplyCreateDto dto,
            @RequestPart(value = "files", required = false) List<MultipartFile> files) {
        List<MultipartFile> safeFiles = files == null ? List.of() : files;
        requireTextOrFiles(dto.getContent(), safeFiles);
        return createReply(postId, principal.userId(), dto, safeFiles);
    }

    @GetMapping
    public ResponseEntity<List<ForumReplyResponseDto>> getRepliesByPost(@PathVariable Long postId,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size) {
        forumPostService.getPublishedById(postId);
        List<ForumReply> replies = forumReplyService.findByPostId(postId, page, size);
        List<ForumReplyResponseDto> dtos = replies.stream().map(this::toResponseDto).collect(Collectors.toList());
        return ResponseEntity.ok(dtos);
    }

    @GetMapping("/{replyId}")
    public ResponseEntity<ForumReplyResponseDto> getReplyById(
            @PathVariable Long postId,
            @PathVariable Long replyId) {
        forumPostService.getPublishedById(postId);
        ForumReply reply = forumReplyService.getById(replyId);
        // Verify the reply belongs to the specified post
        if (!reply.getPost().getId().equals(postId)) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(toResponseDto(reply));
    }

    @PutMapping("/{replyId}")
    public ResponseEntity<ForumReplyResponseDto> updateReply(
            @PathVariable Long postId,
            @PathVariable Long replyId,
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @Valid @RequestBody ForumReplyUpdateDto dto) {

        forumPostService.getPublishedById(postId);

        ForumReply existing = forumReplyService.getById(replyId);
        
        // Verify the reply belongs to the specified post
        if (!existing.getPost().getId().equals(postId)) {
            return ResponseEntity.notFound().build();
        }
        requireOwner(existing, principal.userId());

        // Optionally, you might want to check that the updating user is the author; omitted for simplicity
        if (dto.getContent() != null) {
            String content = dto.getContent().strip();
            if (content.isBlank() && (existing.getAttachments() == null || existing.getAttachments().isEmpty())) {
                throw new InvalidForumContributionException("Write a reply or attach a PDF, audio, or video file");
            }
            existing.setContent(content);
        }

        ForumReply saved = forumReplyService.create(existing);
        return ResponseEntity.ok(toResponseDto(saved));
    }

    @DeleteMapping("/{replyId}")
    public ResponseEntity<Void> deleteReply(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @PathVariable Long postId,
            @PathVariable Long replyId) {
        forumPostService.getPublishedById(postId);
        ForumReply reply = forumReplyService.getById(replyId);
        
        // Verify the reply belongs to the specified post
        if (!reply.getPost().getId().equals(postId)) {
            return ResponseEntity.notFound().build();
        }
        requireOwner(reply, principal.userId());
        
        forumAttachmentService.deleteForReply(replyId);
        forumReplyService.delete(replyId);
        return ResponseEntity.noContent().build();
    }

    private ForumReplyResponseDto toResponseDto(ForumReply r) {
        if (r == null) return null;
        Long postId = null;
        Long authorId = null;
        String authorUsername = null;
        if (r.getPost() != null) {
            postId = r.getPost().getId();
        }
        if (r.getAuthor() != null) {
            authorId = r.getAuthor().getId();
            authorUsername = r.getAuthor().getUsername();
        }

        return ForumReplyResponseDto.builder()
                .id(r.getId())
                .postId(postId)
                .content(r.getContent())
                .authorId(authorId)
                .authorUsername(authorUsername)
                .attachments(r.getAttachments() == null ? List.of() : r.getAttachments().stream()
                        .filter(attachment -> attachment.getModerationStatus() == ModerationStatus.APPROVED)
                        .map(ForumAttachmentResponseDto::from)
                        .toList())
                .attachmentsAwaitingReview(r.getAttachments() != null && r.getAttachments().stream()
                        .anyMatch(attachment -> attachment.getModerationStatus() == null
                                || attachment.getModerationStatus() == ModerationStatus.PENDING
                                || attachment.getModerationStatus() == ModerationStatus.NEEDS_FIXING))
                .createdAt(r.getCreatedAt())
                .updatedAt(r.getUpdatedAt())
                .build();
    }

    private ResponseEntity<ForumReplyResponseDto> createReply(
            Long postId,
            Long userId,
            ForumReplyCreateDto dto,
            List<MultipartFile> files
    ) {
        writeLimits.check("reply:" + userId, 120, java.time.Duration.ofHours(1));
        ForumReply toSave = new ForumReply();
        toSave.setContent(dto.getContent() == null ? "" : dto.getContent().strip());

        com.studywebsite.model.ForumPost post = forumPostService.getPublishedById(postId);
        toSave.setPost(post);
        User author = new User();
        author.setId(userId);
        toSave.setAuthor(author);

        ForumReply saved = forumReplyService.create(toSave);
        saved.getAttachments().addAll(forumAttachmentService.attachToReply(saved, files));
        ForumReplyResponseDto response = toResponseDto(saved);
        return ResponseEntity.created(URI.create("/api/forum/posts/" + postId + "/replies/" + saved.getId())).body(response);
    }

    private void requireTextOrFiles(String content, List<MultipartFile> files) {
        if ((content == null || content.isBlank()) && files.isEmpty()) {
            throw new InvalidForumContributionException("Write a reply or attach a PDF, audio, or video file");
        }
    }

    private void requireOwner(ForumReply reply, Long userId) {
        if (reply.getAuthor() == null || !userId.equals(reply.getAuthor().getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the author can change this comment");
        }
    }
}


