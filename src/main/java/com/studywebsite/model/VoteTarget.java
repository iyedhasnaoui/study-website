package com.studywebsite.model;

import java.util.Arrays;
import java.util.Optional;

/** What a member can upvote. The path segment is how the API names it ({@code /api/votes/forum-post/12}). */
public enum VoteTarget {
    FORUM_POST("forum-post", "post"),
    FORUM_REPLY("forum-reply", "reply"),
    MATERIAL("material", "learning material"),
    ROADMAP("roadmap", "roadmap");

    private final String path;
    private final String noun;

    VoteTarget(String path, String noun) {
        this.path = path;
        this.noun = noun;
    }

    public String path() {
        return path;
    }

    public String noun() {
        return noun;
    }

    public static Optional<VoteTarget> fromPath(String path) {
        return Arrays.stream(values()).filter(target -> target.path.equals(path)).findFirst();
    }
}
