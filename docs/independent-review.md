# Independent review

Administrators can view and edit their own queued content. A different administrator must accept it, reject it or request fixes. For a pending edit, both the original author and the person who submitted the revision are excluded from the decision. Older edits without a recorded submitter default to the original author.

The submitting administrator can withdraw a queued submission. A new submission stays unpublished as `WITHDRAWN` until edited and submitted again. Withdrawing a revision discards the proposed changes and keeps the published version.

For existing PostgreSQL databases, apply [the independent review migration](security/independent-review.sql) before upgrading the API. Fresh development databases use the generated schema.
