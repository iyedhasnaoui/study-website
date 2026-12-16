package com.studywebsite.service;

import com.studywebsite.model.ForumPost;
import com.studywebsite.model.ForumReply;
import com.studywebsite.model.VoteTarget;
import com.studywebsite.repository.ForumPostRepository;
import com.studywebsite.repository.ForumReplyRepository;
import com.studywebsite.service.vote.VoteService;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class ForumPostService {
    private final ForumPostRepository forumPostRepository;
    private final ForumReplyRepository forumReplyRepository;
    private final VoteService voteService;

    public ForumPost create(ForumPost post) {
        return forumPostRepository.save(post);
    }

    public ForumPost getById(Long id) {
        return forumPostRepository.findById(id).orElseThrow(() -> new EntityNotFoundException("ForumPost entity not found"));
    }

    public List<ForumPost> getAll() {
        return forumPostRepository.findAll();
    }

    public void delete(Long id) {
        if (!forumPostRepository.existsById(id)) {
            throw new EntityNotFoundException("ForumPost entity not found");
        }
        // The database removes the replies with the post; their votes and the post's go first.
        voteService.forget(VoteTarget.FORUM_REPLY, forumReplyRepository.findByPost_Id(id).stream().map(ForumReply::getId).toList());
        voteService.forget(VoteTarget.FORUM_POST, List.of(id));
        forumPostRepository.deleteById(id);
    }

    public List<ForumPost> findByAuthorId(Long authorId) {
        return forumPostRepository.findByAuthor_Id(authorId);
    }

    public List<ForumPost> searchByTitle(String titlePart) {
        return forumPostRepository.findByTitleContainingIgnoreCase(titlePart);
    }
}

