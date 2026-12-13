package com.studywebsite.controller;

import com.studywebsite.config.SecurityConfig;
import com.studywebsite.model.ForumAttachment;
import com.studywebsite.model.ForumPost;
import com.studywebsite.model.ForumReply;
import com.studywebsite.model.ModerationStatus;
import com.studywebsite.repository.ForumAttachmentRepository;
import com.studywebsite.security.BearerTokenAuthenticationFilter;
import com.studywebsite.service.auth.AuthTokenService;
import com.studywebsite.service.media.ForumAttachmentService;
import com.studywebsite.service.media.ForumAttachmentStorageService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Optional;
import java.util.stream.Stream;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = ForumAttachmentController.class,
        properties = "spring.docker.compose.enabled=false")
@Import({SecurityConfig.class, BearerTokenAuthenticationFilter.class, ForumAttachmentService.class})
class ForumAttachmentSecurityTest {
    private static final String CONTENT_URL = "/api/forum/attachments/7/content";
    private static final byte[] FILE_BYTES = "%PDF-test".getBytes(StandardCharsets.UTF_8);

    @Autowired private MockMvc mockMvc;
    @MockitoBean private ForumAttachmentRepository attachmentRepository;
    @MockitoBean private ForumAttachmentStorageService storageService;
    @MockitoBean private AuthTokenService authTokenService;
    @MockitoBean private com.studywebsite.service.media.UploadQuotaService uploadQuotaService;

    @ParameterizedTest(name = "reply={0}, status={1}")
    @MethodSource("parentStatuses")
    void anonymousDownloadFollowsParentPublication(boolean replyAttachment, ModerationStatus status) throws Exception {
        stubAttachment(replyAttachment, status);
        if (status == null || status == ModerationStatus.APPROVED) {
            stubFile();
            mockMvc.perform(get(CONTENT_URL))
                    .andExpect(status().isOk())
                    .andExpect(content().contentType(MediaType.APPLICATION_PDF))
                    .andExpect(content().bytes(FILE_BYTES))
                    .andExpect(header().string(HttpHeaders.CONTENT_LENGTH, String.valueOf(FILE_BYTES.length)))
                    .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, containsString("inline;")))
                    .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, containsString("lesson.pdf")))
                    .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));
            verify(storageService).load("stored.rendered.pdf");
        } else {
            expectHidden();
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void moderationChangeRevokesPreviouslyPublishedDownload(boolean replyAttachment) throws Exception {
        ForumAttachment attachment = stubAttachment(replyAttachment, ModerationStatus.APPROVED);
        stubFile();
        mockMvc.perform(get(CONTENT_URL)).andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));
        clearInvocations(storageService);

        ForumPost post = replyAttachment ? attachment.getReply().getPost() : attachment.getPost();
        post.setModerationStatus(ModerationStatus.REJECTED);
        expectHidden();
    }

    @ParameterizedTest
    @ValueSource(strings = {"USER", "ADMIN"})
    void authenticationDoesNotBypassPublicDownloadPolicy(String role) throws Exception {
        stubAttachment(false, ModerationStatus.PENDING);
        mockMvc.perform(get(CONTENT_URL).with(user("viewer").roles(role)))
                .andExpect(status().isNotFound());
        verifyNoInteractions(storageService);
    }

    @Test
    void missingAttachmentReturnsSameNotFoundAsHiddenAttachment() throws Exception {
        when(attachmentRepository.findById(7L)).thenReturn(Optional.empty());
        expectHidden();
    }

    @Test
    void attachmentWithoutContributionIsNotServed() throws Exception {
        when(attachmentRepository.findById(7L)).thenReturn(Optional.of(new ForumAttachment()));
        expectHidden();
    }

    @Test
    void replyWithoutParentPostIsNotServed() throws Exception {
        ForumAttachment attachment = new ForumAttachment();
        attachment.setReply(new ForumReply());
        when(attachmentRepository.findById(7L)).thenReturn(Optional.of(attachment));
        expectHidden();
    }

    @Test
    void ambiguousContributionReferencesAreNotServed() throws Exception {
        ForumAttachment attachment = stubAttachment(false, ModerationStatus.APPROVED);
        ForumPost hiddenPost = new ForumPost();
        hiddenPost.setModerationStatus(ModerationStatus.PENDING);
        ForumReply reply = new ForumReply();
        reply.setPost(hiddenPost);
        attachment.setReply(reply);
        expectHidden();
    }

    @Test
    void replyFileRequiresItsOwnApproval() throws Exception {
        var attachment = stubAttachment(true, ModerationStatus.APPROVED);
        attachment.setModerationStatus(ModerationStatus.PENDING);
        expectHidden();
        attachment.setModerationStatus(ModerationStatus.APPROVED);
        stubFile();
        mockMvc.perform(get(CONTENT_URL)).andExpect(status().isOk());
    }

    @Test
    void originalPdfIsHiddenEvenAfterApproval() throws Exception {
        stubAttachment(false, ModerationStatus.APPROVED).setStoredFilename("original.pdf");
        expectHidden();
    }

    private ForumAttachment stubAttachment(boolean replyAttachment, ModerationStatus status) {
        ForumPost post = new ForumPost();
        post.setModerationStatus(status);
        ForumAttachment attachment = new ForumAttachment();
        attachment.setId(7L);
        attachment.setStoredFilename("stored.rendered.pdf");
        attachment.setOriginalFilename("lesson.pdf");
        attachment.setMimeType("application/pdf");
        attachment.setType(com.studywebsite.model.ForumAttachmentType.PDF);
        attachment.setModerationStatus(ModerationStatus.APPROVED);
        attachment.setSizeBytes((long) FILE_BYTES.length);
        if (replyAttachment) {
            ForumReply reply = new ForumReply();
            reply.setPost(post);
            attachment.setReply(reply);
        } else {
            attachment.setPost(post);
        }
        when(attachmentRepository.findById(7L)).thenReturn(Optional.of(attachment));
        return attachment;
    }

    private void stubFile() {
        when(storageService.load("stored.rendered.pdf")).thenReturn(new ByteArrayResource(FILE_BYTES));
    }

    private void expectHidden() throws Exception {
        mockMvc.perform(get(CONTENT_URL))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Forum attachment not found"));
        verifyNoInteractions(storageService);
    }

    private static Stream<Arguments> parentStatuses() {
        return Stream.of(false, true).flatMap(reply ->
                Stream.concat(Stream.<ModerationStatus>of((ModerationStatus) null),
                                Arrays.stream(ModerationStatus.values()))
                        .map(status -> Arguments.of(reply, status)));
    }
}
