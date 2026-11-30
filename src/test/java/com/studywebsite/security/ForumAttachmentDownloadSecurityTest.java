package com.studywebsite.security;

import com.studywebsite.model.ForumAttachment;
import com.studywebsite.model.ForumAttachmentType;
import com.studywebsite.model.ForumPost;
import com.studywebsite.model.ForumReply;
import com.studywebsite.model.ModerationStatus;
import com.studywebsite.model.User;
import com.studywebsite.repository.ForumAttachmentRepository;
import com.studywebsite.repository.ForumPostRepository;
import com.studywebsite.repository.ForumReplyRepository;
import com.studywebsite.repository.UserRepository;
import com.studywebsite.support.TestAuth;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The public download route serves a file only when its single parent contribution is published. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:attachmentdownloads;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.sql.init.mode=never",
        "spring.docker.compose.enabled=false"
})
@AutoConfigureMockMvc
class ForumAttachmentDownloadSecurityTest {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired ForumPostRepository posts;
    @Autowired ForumReplyRepository replies;
    @Autowired ForumAttachmentRepository attachments;
    @MockitoBean JwtDecoder decoder;
    @TempDir static Path storage;

    @DynamicPropertySource
    static void storage(DynamicPropertyRegistry properties) {
        properties.add("app.upload.forum-directory", storage::toString);
    }

    @Test
    void publishedPostAndReplyAttachmentsAreServed() throws Exception {
        User author = user();
        ForumPost post = post(author, ModerationStatus.APPROVED);
        ForumReply reply = replies.saveAndFlush(ForumReply.builder().post(post).author(author).content("Reply").build());

        expect(attachment(author, post, null), 200);
        expect(attachment(author, null, reply), 200);
    }

    @Test
    void attachmentsOfUnpublishedPostsStayHiddenEvenFromTheirAuthor() throws Exception {
        User author = user();
        ForumAttachment hidden = attachment(author, post(author, ModerationStatus.PENDING), null);
        expect(hidden, 404);
        mvc.perform(get(url(hidden)).with(TestAuth.contributor(author.getId()))).andExpect(status().isNotFound());
    }

    @Test
    void orphanedAndAmbiguousAttachmentsFailClosed() throws Exception {
        User author = user();
        ForumPost published = post(author, ModerationStatus.APPROVED);
        ForumPost pending = post(author, ModerationStatus.PENDING);
        ForumReply replyOnPending = replies.saveAndFlush(ForumReply.builder().post(pending).author(author).content("r").build());

        expect(attachment(author, null, null), 404);
        // Linked to both a published post and a reply under a hidden post: never pick the public parent.
        expect(attachment(author, published, replyOnPending), 404);
    }

    private void expect(ForumAttachment attachment, int status) throws Exception {
        mvc.perform(get(url(attachment))).andExpect(status().is(status));
    }

    private static String url(ForumAttachment attachment) {
        return "/api/forum/attachments/" + attachment.getId() + "/content";
    }

    private ForumAttachment attachment(User author, ForumPost post, ForumReply reply) throws Exception {
        String stored = UUID.randomUUID() + ".pdf";
        byte[] bytes = "%PDF-1.4 fixture".getBytes();
        Files.write(storage.resolve(stored), bytes);
        return attachments.saveAndFlush(ForumAttachment.builder().post(post).reply(reply).author(author)
                .originalFilename("file.pdf").storedFilename(stored).mimeType("application/pdf")
                .type(ForumAttachmentType.PDF).sizeBytes((long) bytes.length).build());
    }

    private ForumPost post(User author, ModerationStatus status) {
        return posts.saveAndFlush(ForumPost.builder().author(author).title("Post " + UUID.randomUUID())
                .content("Body").moderationStatus(status).build());
    }

    private User user() {
        String name = "download." + UUID.randomUUID().toString().substring(0, 8);
        return users.saveAndFlush(User.builder().username(name).email(name + "@example.test")
                .passwordHash("external").build());
    }
}
