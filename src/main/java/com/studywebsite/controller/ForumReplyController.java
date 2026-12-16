package com.studywebsite.controller;

import com.studywebsite.security.AuthorVisibility;
import com.studywebsite.dto.ForumReplyCreateDto;
import com.studywebsite.dto.ForumAttachmentResponseDto;
import com.studywebsite.dto.ForumReplyResponseDto;
import com.studywebsite.dto.ForumReplyUpdateDto;
import com.studywebsite.model.ForumPost;
import com.studywebsite.model.ForumReply;
import com.studywebsite.model.ModerationStatus;
import com.studywebsite.model.User;
import com.studywebsite.model.VoteTarget;
import com.studywebsite.security.AuthenticatedUserPrincipal;
import com.studywebsite.security.CurrentUser;
import com.studywebsite.service.ForumPostService;
import com.studywebsite.service.ForumReplyService;
import com.studywebsite.service.media.ForumAttachmentService;
import com.studywebsite.service.media.InvalidForumContributionException;
import com.studywebsite.service.vote.VoteService;
import jakarta.persistence.EntityNotFoundException;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.net.URI;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/forum/posts/{postId}/replies")
@RequiredArgsConstructor
public class ForumReplyController {

    private final ForumPostService forumPostService;
    private final ForumReplyService forumReplyService;
    private final ForumAttachmentService forumAttachmentService;
    private final com.studywebsite.security.WriteRateLimiter writeRateLimiter;
    private final com.studywebsite.service.vote.VoteService voteService;

    @PreAuthorize("hasAnyRole('CONTRIBUTOR','ADMIN')")
    @Transactional
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ForumReplyResponseDto> createReply(
            @PathVariable Long postId,
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @Valid @RequestBody ForumReplyCreateDto dto) {

        requireTextOrFiles(dto.getContent(), List.of());
        return createReply(postId, principal.userId(), dto, List.of());
    }

    @PreAuthorize("hasAnyRole('CONTRIBUTOR','ADMIN')")
    @Transactional
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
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
    public ResponseEntity<List<ForumReplyResponseDto>> getRepliesByPost(@PathVariable Long postId) {
        requirePublishedPost(postId);
        List<ForumReply> replies = forumReplyService.findByPostId(postId).stream()
                .filter(this::hasVisibleAuthors).toList();
        Map<Long, VoteService.Tally> votes = voteService.tallies(VoteTarget.FORUM_REPLY,
                replies.stream().map(ForumReply::getId).toList(), CurrentUser.find().orElse(null));
        List<ForumReplyResponseDto> dtos = replies.stream()
                .map(reply -> toResponseDto(reply, votes.get(reply.getId()))).collect(Collectors.toList());
        return ResponseEntity.ok(dtos);
    }

    @GetMapping("/{replyId}")
    public ResponseEntity<ForumReplyResponseDto> getReplyById(
            @PathVariable Long postId,
            @PathVariable Long replyId) {
        requirePublishedPost(postId);
        ForumReply reply = forumReplyService.getById(replyId);
        // Verify the reply belongs to the specified post
        if (!reply.getPost().getId().equals(postId) || !hasVisibleAuthors(reply)) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(toResponseDto(reply));
    }

    @PreAuthorize("hasAnyRole('CONTRIBUTOR','ADMIN')")
    @PutMapping("/{replyId}")
    public ResponseEntity<ForumReplyResponseDto> updateReply(
            @PathVariable Long postId,
            @PathVariable Long replyId,
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @Valid @RequestBody ForumReplyUpdateDto dto) {

        requirePublishedPost(postId);
        ForumReply existing = forumReplyService.getById(replyId);
        
        // Verify the reply belongs to the specified post
        if (!existing.getPost().getId().equals(postId)) {
            return ResponseEntity.notFound().build();
        }
        requireOwner(existing, principal);

        // Optionally, you might want to check that the updating user is the author; omitted for simplicity
        if (dto.getContent() != null) {
            String content = dto.getContent().strip();
            if (content.isBlank() && (existing.getAttachments() == null || existing.getAttachments().isEmpty())) {
                throw new InvalidForumContributionException("Write a reply or attach a PDF, audio, or video file");
            }
            if (!content.equals(existing.getContent())) {
                existing.setEditedAt(LocalDateTime.now());
            }
            existing.setContent(content);
        }

        ForumReply saved = forumReplyService.create(existing);
        return ResponseEntity.ok(toResponseDto(saved));
    }

    @PreAuthorize("hasRole('ADMIN')")
    @DeleteMapping("/{replyId}")
    public ResponseEntity<Void> deleteReply(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @PathVariable Long postId,
            @PathVariable Long replyId) {
        ForumReply reply = forumReplyService.getById(replyId);
        
        // Verify the reply belongs to the specified post
        if (!reply.getPost().getId().equals(postId)) {
            return ResponseEntity.notFound().build();
        }
        requireOwner(reply, principal);
        
        forumAttachmentService.deleteForReply(replyId);
        forumReplyService.delete(replyId);
        return ResponseEntity.noContent().build();
    }

    private boolean hasVisibleAuthors(ForumReply reply) {
        return AuthorVisibility.isVisible(reply.getAuthor())
                && reply.getPost() != null
                && AuthorVisibility.isVisible(reply.getPost().getAuthor());
    }

    private ForumReplyResponseDto toResponseDto(ForumReply r) {
        if (r == null) return null;
        return toResponseDto(r, voteService.tally(VoteTarget.FORUM_REPLY, r.getId(), CurrentUser.find().orElse(null)));
    }

    private ForumReplyResponseDto toResponseDto(ForumReply r, VoteService.Tally tally) {
        if (r == null) return null;
        VoteService.Tally votes = tally == null ? VoteService.Tally.NONE : tally;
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
                        .map(ForumAttachmentResponseDto::from)
                        .toList())
                .createdAt(r.getCreatedAt())
                .updatedAt(r.getUpdatedAt())
                .editedAt(r.getEditedAt())
                .upvotes(votes.upvotes())
                .upvoted(votes.upvoted())
                .build();
    }

    private ResponseEntity<ForumReplyResponseDto> createReply(
            Long postId,
            Long userId,
            ForumReplyCreateDto dto,
            List<MultipartFile> files
    ) {
        writeRateLimiter.check(com.studywebsite.security.WriteRateLimiter.Action.REPLY, userId);
        ForumReply toSave = new ForumReply();
        toSave.setContent(dto.getContent() == null ? "" : dto.getContent().strip());

        toSave.setPost(requirePublishedPost(postId));
        User author = new User();
        author.setId(userId);
        toSave.setAuthor(author);

        ForumReply saved = forumReplyService.create(toSave);
        saved.getAttachments().addAll(forumAttachmentService.attachToReply(saved, files));
        ForumReplyResponseDto response = toResponseDto(saved);
        return ResponseEntity.created(URI.create("/api/forum/posts/" + postId + "/replies/" + saved.getId())).body(response);
    }

    private ForumPost requirePublishedPost(Long postId) {
        ForumPost post = forumPostService.getById(postId);
        ModerationStatus status = post.getModerationStatus();
        if (status != null && status != ModerationStatus.APPROVED) {
            throw new EntityNotFoundException("Forum post not found");
        }
        return post;
    }

    private void requireTextOrFiles(String content, List<MultipartFile> files) {
        if ((content == null || content.isBlank()) && files.isEmpty()) {
            throw new InvalidForumContributionException("Write a reply or attach a PDF, audio, or video file");
        }
    }

    /** Admins may act on anyone's content; everyone else only on their own. */
    private void requireOwner(ForumReply reply, AuthenticatedUserPrincipal principal) {
        if (principal.isAdmin()) {
            return;
        }
        if (reply.getAuthor() == null || !principal.userId().equals(reply.getAuthor().getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the author can change this comment");
        }
    }
}


