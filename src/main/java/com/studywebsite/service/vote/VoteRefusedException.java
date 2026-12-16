package com.studywebsite.service.vote;

/** An upvote the member may not give (their own content). Answered with 403 and the message. */
public class VoteRefusedException extends RuntimeException {
    public VoteRefusedException(String message) {
        super(message);
    }
}
