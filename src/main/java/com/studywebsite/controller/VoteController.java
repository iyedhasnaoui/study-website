package com.studywebsite.controller;

import com.studywebsite.model.VoteTarget;
import com.studywebsite.security.AuthenticatedUserPrincipal;
import com.studywebsite.security.CurrentUser;
import com.studywebsite.service.vote.VoteService;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Upvotes: {@code PUT} gives one, {@code DELETE} takes it back. Any signed-in member (viewers included);
 * writes need an account by the security config, so no role check here.
 */
@RestController
@RequestMapping("/api/votes/{type}/{id}")
@RequiredArgsConstructor
public class VoteController {

    private final VoteService voteService;

    public record VoteResponse(long upvotes, boolean upvoted) {
        static VoteResponse of(VoteService.Tally tally) {
            return new VoteResponse(tally.upvotes(), tally.upvoted());
        }
    }

    @PutMapping
    public VoteResponse upvote(@PathVariable String type, @PathVariable Long id) {
        AuthenticatedUserPrincipal principal = CurrentUser.require();
        return VoteResponse.of(voteService.upvote(target(type), id, principal));
    }

    @DeleteMapping
    public VoteResponse removeUpvote(@PathVariable String type, @PathVariable Long id) {
        AuthenticatedUserPrincipal principal = CurrentUser.require();
        return VoteResponse.of(voteService.removeUpvote(target(type), id, principal));
    }

    private static VoteTarget target(String type) {
        return VoteTarget.fromPath(type).orElseThrow(() -> new EntityNotFoundException("Nothing to upvote here"));
    }
}
