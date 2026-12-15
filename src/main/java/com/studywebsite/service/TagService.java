package com.studywebsite.service;

import com.studywebsite.dto.TagProposalDto;
import com.studywebsite.dto.TagSelectionDto;
import com.studywebsite.dto.zitouna.ZitounaDtos;
import com.studywebsite.model.*;
import com.studywebsite.repository.TagTypeDefinitionRepository;
import com.studywebsite.repository.UserRepository;
import com.studywebsite.repository.ZitounaTagRepository;
import jakarta.annotation.PostConstruct;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.text.Normalizer;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class TagService {

    private final TagTypeDefinitionRepository typeRepository;
    private final ZitounaTagRepository tagRepository;
    private final UserRepository userRepository;
    private final com.studywebsite.security.WriteRateLimiter writeRateLimiter;

    private static final String EXCHANGE_LABELS = "Home,Host";

    @PostConstruct
    @Transactional
    public void seedTaxonomy() {
        if (typeRepository.count() > 0) {
            // Databases seeded before institution labels existed: give Exchange its Home/Host labels once
            typeRepository.findByNameIgnoreCase("Exchange")
                    .filter(type -> type.getInstitutionLabels() == null)
                    .ifPresent(type -> {
                        type.setInstitutionLabels(EXCHANGE_LABELS);
                        typeRepository.save(type);
                    });
            return;
        }

        TagTypeDefinition university = saveType("University", TagField.INSTITUTION, 0, 0);
        saveType("Company", TagField.INSTITUTION, 0, 0);
        saveType("Research institute", TagField.INSTITUTION, 0, 0);
        saveType("Bachelor", TagField.PROGRAM, 1, 0);
        saveType("Master", TagField.PROGRAM, 1, 0);
        saveType("Scholarship", TagField.PROGRAM, 1, 0);
        saveType("Werkstudent", TagField.PROGRAM, 1, 0);
        TagTypeDefinition exchange = saveType("Exchange", TagField.PROGRAM, 2, 0);
        exchange.setInstitutionLabels(EXCHANGE_LABELS);
        exchange = typeRepository.save(exchange);
        saveType("Double degree", TagField.PROGRAM, 2, 0);
        TagTypeDefinition course = saveType("Course", TagField.TOPIC, 1, 1);
        saveType("Process", TagField.TOPIC, 1, 1);
        saveType("Step", TagField.TOPIC, 1, 1);
        saveType("Subtopic", TagField.SUBTOPIC, 0, 0);

        saveApprovedTag("TUM", university, null, "TU München,Technical University of Munich");
        saveApprovedTag("University of Singapore", university, null, "NUS,National University of Singapore");
        saveApprovedTag("Exchange program", exchange, null, "Austauschprogramm");
        saveApprovedTag("Analysis 1", course, null, "Calculus 1");
    }

    @Transactional(readOnly = true)
    public List<ZitounaDtos.TagTypeResponse> listTypes() {
        return typeRepository.findByActiveTrueOrderByFieldAscNameAsc().stream().map(this::toResponse).toList();
    }

    @Transactional
    public ZitounaDtos.TagTypeResponse createType(ZitounaDtos.TagTypeRequest request) {
        typeRepository.findByNameIgnoreCase(request.name().trim()).ifPresent(existing -> {
            throw new IllegalArgumentException("A tag type with this name already exists");
        });
        return toResponse(typeRepository.save(TagTypeDefinition.builder()
                .name(request.name().trim())
                .field(request.field())
                .minimumInstitutions(orZero(request.minimumInstitutions()))
                .minimumPrograms(orZero(request.minimumPrograms()))
                .active(request.active() == null || request.active())
                .institutionLabels(joinLabels(request.institutionLabels()))
                .build()));
    }

    @Transactional
    public ZitounaDtos.TagTypeResponse updateType(Long id, ZitounaDtos.TagTypeRequest request) {
        TagTypeDefinition type = typeRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Tag type not found"));
        typeRepository.findByNameIgnoreCase(request.name().trim())
                .filter(existing -> !existing.getId().equals(id))
                .ifPresent(existing -> {
                    throw new IllegalArgumentException("A tag type with this name already exists");
                });
        type.setName(request.name().trim());
        type.setField(request.field());
        type.setMinimumInstitutions(orZero(request.minimumInstitutions()));
        type.setMinimumPrograms(orZero(request.minimumPrograms()));
        type.setActive(request.active() == null || request.active());
        // Callers that don't send labels keep the type's current ones
        if (request.institutionLabels() != null) type.setInstitutionLabels(joinLabels(request.institutionLabels()));
        return toResponse(typeRepository.save(type));
    }

    @Transactional(readOnly = true)
    public List<ZitounaDtos.TagResponse> listTags(TagStatus status, TagField field, String query) {
        String cleanQuery = query == null || query.isBlank() ? null : query.trim();
        return tagRepository.search(status == null ? TagStatus.APPROVED : status, field, cleanQuery)
                .stream().map(this::toResponse).toList();
    }

    /**
     * Tag listing for non-admin callers. Approved tags are public; a proposal is visible only to the
     * user who proposed it; rejected tags are never listed. Moderation reasons are never exposed.
     */
    @Transactional(readOnly = true)
    public List<ZitounaDtos.TagResponse> listPublicTags(TagStatus status, TagField field, String query, Long callerId) {
        TagStatus requested = status == null ? TagStatus.APPROVED : status;
        String cleanQuery = query == null || query.isBlank() ? null : query.trim();
        if (requested == TagStatus.APPROVED) {
            return tagRepository.search(TagStatus.APPROVED, field, cleanQuery).stream().map(this::toPublicResponse).toList();
        }
        if (requested == TagStatus.PROPOSED && callerId != null) {
            return tagRepository.search(TagStatus.PROPOSED, field, cleanQuery).stream()
                    .filter(tag -> tag.getProposedBy() != null && callerId.equals(tag.getProposedBy().getId()))
                    .map(this::toPublicResponse)
                    .toList();
        }
        return List.of();
    }

    @Transactional
    public ZitounaDtos.TagResponse propose(ZitounaDtos.TagProposalRequest request, Long userId) {
        ZitounaTag parent = requireValidParent(request.field(), request.parentId());
        TagTypeDefinition requestedType = request.typeId() == null
                ? null : requireProposableType(request.typeId(), request.field());
        Optional<ZitounaTag> existing = findExisting(request.name(), parent);
        if (existing.isPresent()) {
            ZitounaTag tag = existing.get();
            if (tag.getType().getField() != request.field()) {
                throw new IllegalArgumentException(tag.getName() + " is already a "
                        + tag.getType().getField().name().toLowerCase() + " tag");
            }
            if (tag.getStatus() == TagStatus.REJECTED) {
                throw new IllegalArgumentException("This tag was rejected and cannot be proposed again");
            }
            throw new IllegalArgumentException(tag.getStatus() == TagStatus.APPROVED
                    ? "An approved tag with this name already exists"
                    : "A proposal with this name is already awaiting review");
        }

        // Only proposals that create a new tag count against the budget.
        writeRateLimiter.check(com.studywebsite.security.WriteRateLimiter.Action.TAG_PROPOSAL, userId);
        TagTypeDefinition type = requestedType == null ? defaultType(request.field()) : requestedType;
        User proposer = userId == null ? null : userRepository.findById(userId).orElse(null);
        ZitounaTag tag = ZitounaTag.builder()
                .name(request.name().trim())
                .normalizedName(normalize(request.name()))
                .type(type)
                .parent(parent)
                .status(TagStatus.PROPOSED)
                .proposedBy(proposer)
                .build();
        return toResponse(tagRepository.save(tag));
    }

    @Transactional
    public ZitounaDtos.TagResponse createApprovedTag(ZitounaDtos.TagCreateRequest request) {
        TagTypeDefinition type = typeRepository.findById(request.typeId())
                .orElseThrow(() -> new EntityNotFoundException("Tag type not found"));
        if (!Boolean.TRUE.equals(type.getActive())) {
            throw new IllegalArgumentException("Tags can only use an active tag type");
        }
        ZitounaTag parent = requireValidParent(type.getField(), request.parentId());
        if (findExisting(request.name(), parent).isPresent()) {
            throw new IllegalArgumentException("A tag with this name already exists");
        }
        ZitounaTag tag = ZitounaTag.builder()
                .name(request.name().trim())
                .normalizedName(normalize(request.name()))
                .type(type)
                .parent(parent)
                .status(TagStatus.APPROVED)
                .aliases(joinAliases(request.aliases()))
                .build();
        return toResponse(tagRepository.save(tag));
    }

    @Transactional
    public ZitounaDtos.TagResponse approve(Long tagId, ZitounaDtos.TagDecisionRequest request) {
        ZitounaTag tag = requireTag(tagId);
        TagTypeDefinition type = typeRepository.findById(request.typeId())
                .orElseThrow(() -> new EntityNotFoundException("Tag type not found"));
        if (!Boolean.TRUE.equals(type.getActive()) || type.getField() != tag.getType().getField()) {
            throw new IllegalArgumentException("A proposed tag must be approved with an active type in its field");
        }
        requireValidParent(type.getField(), tag.getParent() == null ? null : tag.getParent().getId());
        tag.setType(type);
        tag.setAliases(joinAliases(request.aliases()));
        tag.setDecisionReason(request.reason());
        tag.setStatus(TagStatus.APPROVED);
        return toResponse(tagRepository.save(tag));
    }

    @Transactional
    public ZitounaDtos.TagResponse reject(Long tagId, ZitounaDtos.ModerationDecisionRequest request) {
        ZitounaTag tag = requireTag(tagId);
        tag.setStatus(TagStatus.REJECTED);
        tag.setDecisionReason(request == null ? null : request.note());
        return toResponse(tagRepository.save(tag));
    }

    @Transactional
    public AppliedTags resolveSelection(TagSelectionDto selection, List<String> legacyNames, Long userId) {
        requireBoundedSelection(selection, legacyNames);
        LinkedHashSet<ZitounaTag> tags = new LinkedHashSet<>();
        List<ZitounaTag> institutionOrder = new ArrayList<>();

        if (selection != null) {
            // Legacy home/partner ids come first, then the institutions in the order they were picked
            ZitounaTag home = resolveApproved(selection.getHomeInstitutionId(), TagField.INSTITUTION, false);
            ZitounaTag partner = resolveApproved(selection.getPartnerInstitutionId(), TagField.INSTITUTION, false);
            if (home != null && partner != null && home.getId().equals(partner.getId())) {
                throw new IllegalArgumentException("Home and partner institutions must be distinct");
            }
            if (home != null) institutionOrder.add(home);
            if (partner != null) institutionOrder.add(partner);

            List<Long> institutionIds = filterInstitutionIds(selection.getInstitutionIds(), home, partner);
            LinkedHashSet<ZitounaTag> pickedInstitutions = new LinkedHashSet<>();
            addIds(pickedInstitutions, institutionIds, TagField.INSTITUTION);
            for (ZitounaTag institution : pickedInstitutions) {
                if (!institutionOrder.contains(institution)) institutionOrder.add(institution);
            }
            tags.addAll(institutionOrder);
            addIds(tags, selection.getProgramIds(), TagField.PROGRAM);
            addIds(tags, selection.getTopicIds(), TagField.TOPIC);
            addIds(tags, selection.getSubtopicIds(), TagField.SUBTOPIC);

            // Proposed institutions go to the position they were given among the institutions (1-based)
            List<Map.Entry<Integer, ZitounaTag>> placed = new ArrayList<>();
            for (TagProposalDto proposal : safe(selection.getProposals())) {
                ZitounaDtos.TagResponse created = propose(new ZitounaDtos.TagProposalRequest(
                        proposal.getName(), proposal.getField(), proposal.getParentId(), proposal.getTypeId()), userId);
                ZitounaTag tag = requireTag(created.id());
                tags.add(tag);
                if (tag.getType().getField() == TagField.INSTITUTION && !institutionOrder.contains(tag)
                        && placed.stream().noneMatch(entry -> entry.getValue().equals(tag))) {
                    Integer position = proposal.getInstitutionPosition();
                    placed.add(Map.entry(position == null || position < 1 ? Integer.MAX_VALUE : position, tag));
                }
            }
            placed.sort(Map.Entry.comparingByKey());
            for (Map.Entry<Integer, ZitounaTag> entry : placed) {
                int index = Math.min(entry.getKey() - 1, institutionOrder.size());
                institutionOrder.add(index, entry.getValue());
            }
        }

        for (String legacyName : safe(legacyNames)) {
            if (legacyName == null || legacyName.isBlank()) continue;
            Optional<ZitounaTag> existing = findExisting(legacyName, null);
            ZitounaTag tag;
            if (existing.isPresent()) {
                tag = existing.get();
                if (tags.contains(tag)) continue;
                if (tag.getStatus() != TagStatus.APPROVED) {
                    String state = tag.getStatus() == TagStatus.REJECTED
                            ? "rejected" : "awaiting admin approval";
                    throw new IllegalArgumentException("Tag is " + state);
                }
            } else {
                ZitounaDtos.TagResponse proposed = propose(
                        new ZitounaDtos.TagProposalRequest(legacyName.trim(), TagField.TOPIC, null), userId);
                tag = requireTag(proposed.id());
            }
            tags.add(tag);
        }

        validateRules(tags);
        if (tags.isEmpty()) {
            throw new IllegalArgumentException("At least one tag is required");
        }
        return new AppliedTags(tags, institutionOrder);
    }

    @Transactional(readOnly = true)
    public ZitounaDtos.TagResponse toResponse(ZitounaTag tag) {
        return new ZitounaDtos.TagResponse(
                tag.getId(),
                tag.getName(),
                tag.getType().getField(),
                tag.getType().getName(),
                tag.getParent() == null ? null : tag.getParent().getId(),
                tag.getParent() == null ? null : tag.getParent().getName(),
                tag.getStatus(),
                splitAliases(tag.getAliases()),
                tag.getDecisionReason()
        );
    }

    /**
     * Rejects oversized selections before any tag is looked up or proposed, so a single request can
     * neither insert an unbounded number of proposals nor trigger unbounded lookups. This also covers
     * callers whose request bodies are not bean-validated (admin edits, queue edits).
     */
    private void requireBoundedSelection(TagSelectionDto selection, List<String> legacyNames) {
        int count = 0;
        for (String name : safe(legacyNames)) {
            if (name != null && name.length() > 120) {
                throw new IllegalArgumentException("Tag names must be at most 120 characters");
            }
            count++;
        }
        if (selection != null) {
            if (safe(selection.getProposals()).size() > 20) {
                throw new IllegalArgumentException("At most 20 new tags can be proposed per contribution");
            }
            count += safe(selection.getInstitutionIds()).size() + safe(selection.getProgramIds()).size()
                    + safe(selection.getTopicIds()).size() + safe(selection.getSubtopicIds()).size()
                    + safe(selection.getProposals()).size();
            if (selection.getHomeInstitutionId() != null) count++;
            if (selection.getPartnerInstitutionId() != null) count++;
        }
        if (count > TagSelectionDto.MAX_TAGS) {
            throw new IllegalArgumentException("At most " + TagSelectionDto.MAX_TAGS + " tags per contribution");
        }
    }

    /** Same as {@link #toResponse} but without the internal moderation reason, for non-admin responses. */
    @Transactional(readOnly = true)
    public ZitounaDtos.TagResponse toPublicResponse(ZitounaTag tag) {
        ZitounaDtos.TagResponse full = toResponse(tag);
        return new ZitounaDtos.TagResponse(full.id(), full.name(), full.field(), full.type(), full.parentId(),
                full.parentName(), full.status(), full.aliases(), null);
    }

    private void validateRules(Set<ZitounaTag> tags) {
        validateRules(tags, ZitounaTag::getType);
    }

    /** {@code typeOf} gives each tag's type, so a planned type change can be checked before it is saved. */
    private void validateRules(Set<ZitounaTag> tags, java.util.function.Function<ZitounaTag, TagTypeDefinition> typeOf) {
        Set<ZitounaTag> inherited = new LinkedHashSet<>();
        for (ZitounaTag selected : tags) {
            ZitounaTag current = selected;
            while (current != null) {
                inherited.add(current);
                current = current.getParent();
            }
        }
        long institutions = inherited.stream().filter(tag -> typeOf.apply(tag).getField() == TagField.INSTITUTION).count();
        long programs = inherited.stream().filter(tag -> typeOf.apply(tag).getField() == TagField.PROGRAM).count();

        for (ZitounaTag tag : inherited) {
            // Approved and proposed tags both carry their type's minimums; rejected tags no longer do
            if (tag.getStatus() == TagStatus.REJECTED) continue;
            TagTypeDefinition type = typeOf.apply(tag);
            if (institutions < orZero(type.getMinimumInstitutions())) {
                throw new IllegalArgumentException(tag.getName() + " (" + type.getName() + ") requires at least "
                        + type.getMinimumInstitutions() + " institution tag(s)");
            }
            if (programs < orZero(type.getMinimumPrograms())) {
                throw new IllegalArgumentException(tag.getName() + " (" + type.getName() + ") requires at least "
                        + type.getMinimumPrograms() + " program or position tag(s)");
            }
        }
    }

    public boolean followsCurrentRules(Set<ZitounaTag> tags) {
        try {
            validateRules(tags == null ? Set.of() : tags);
            return true;
        } catch (IllegalArgumentException ignored) {
            return false;
        }
    }

    /** Whether {@code tags} would still follow the rules once {@code edit} is saved. */
    public boolean followsRulesAfter(Set<ZitounaTag> tags, TagEdit edit) {
        try {
            validateRules(tags == null ? Set.of() : tags,
                    tag -> tag.getId() != null && tag.getId().equals(edit.tag().getId()) ? edit.type() : tag.getType());
            return true;
        } catch (IllegalArgumentException ignored) {
            return false;
        }
    }

    /** A checked, not yet saved change of a tag's name and type (the field follows the type). */
    public record TagEdit(ZitounaTag tag, String name, TagTypeDefinition type) {
        public boolean leavesField(TagField field) {
            return tag.getType().getField() == field && type.getField() != field;
        }
    }

    /** Checks an admin's tag edit without saving it; throws with a readable message when it is not allowed. */
    @Transactional(readOnly = true)
    public TagEdit checkTagEdit(Long id, String name, Long typeId) {
        ZitounaTag tag = requireTag(id);
        if (tag.getStatus() == TagStatus.REJECTED) throw new IllegalArgumentException("A rejected tag cannot be edited");
        if (name == null || name.isBlank()) throw new IllegalArgumentException("A tag name is required");
        String cleanName = name.trim();
        if (cleanName.length() > 120) throw new IllegalArgumentException("Tag names must be at most 120 characters");
        if (typeId == null) throw new IllegalArgumentException("A tag type is required");
        TagTypeDefinition type = typeRepository.findById(typeId)
                .orElseThrow(() -> new EntityNotFoundException("Tag type not found"));
        if (!Boolean.TRUE.equals(type.getActive())) throw new IllegalArgumentException("Choose an active tag type");
        TagField from = tag.getType().getField();
        TagField to = type.getField();
        if (from != to && (from == TagField.SUBTOPIC || to == TagField.SUBTOPIC)) {
            throw new IllegalArgumentException("Tags cannot be moved into or out of the subtopic field");
        }
        if (from != to && tagRepository.existsByParent_IdIn(List.of(tag.getId()))) {
            throw new IllegalArgumentException("Tags that have subtopics cannot move to another field");
        }
        findExisting(cleanName, tag.getParent()).filter(existing -> !existing.getId().equals(tag.getId())).ifPresent(existing -> {
            throw new IllegalArgumentException("A tag named “" + existing.getName() + "” already exists; merge the two instead");
        });
        return new TagEdit(tag, cleanName, type);
    }

    /** Saves a change checked by {@link #checkTagEdit}. Callers handle the content that uses the tag. */
    @Transactional
    public ZitounaTag applyTagEdit(TagEdit edit) {
        ZitounaTag tag = edit.tag();
        String normalized = normalize(edit.name());
        tag.setName(edit.name());
        tag.setNormalizedName(normalized);
        tag.setType(edit.type());
        // The new name is no longer an alias of itself
        tag.setAliases(joinAliases(splitAliases(tag.getAliases()).stream()
                .filter(alias -> !normalize(alias).equals(normalized)).toList()));
        return tagRepository.save(tag);
    }

    /** Same rules a user's selection must satisfy; used when stored content is accepted. */
    public void requireValidTagSet(Set<ZitounaTag> tags) {
        if (tags == null || tags.isEmpty()) throw new IllegalArgumentException("At least one tag is required");
        validateRules(tags);
    }

    /** Merges the given tags into one named {@code name}; returns the surviving tag. Callers must repoint content. */
    @Transactional
    public ZitounaTag mergeTags(List<Long> ids, String name, Long typeId, TagField field) {
        Set<Long> distinct = new LinkedHashSet<>(safe(ids));
        if (distinct.size() < 2) throw new IllegalArgumentException("Select at least two tags to merge");
        if (name == null || name.isBlank()) throw new IllegalArgumentException("A name for the merged tag is required");
        String cleanName = name.trim();
        List<ZitounaTag> tags = distinct.stream().map(this::requireTag).toList();
        ZitounaTag first = tags.get(0);
        for (ZitounaTag tag : tags) {
            if (tag.getStatus() == TagStatus.REJECTED) throw new IllegalArgumentException(tag.getName() + " is rejected and cannot be merged");
            if (tag.getType().getField() != first.getType().getField()) {
                throw new IllegalArgumentException("Only tags of the same field can be merged");
            }
            if (!Objects.equals(tag.getParent() == null ? null : tag.getParent().getId(),
                    first.getParent() == null ? null : first.getParent().getId())) {
                throw new IllegalArgumentException("Only tags with the same parent can be merged");
            }
        }
        TagTypeDefinition type = typeRepository.findById(typeId)
                .orElseThrow(() -> new EntityNotFoundException("Tag type not found"));
        if (!Boolean.TRUE.equals(type.getActive()) || type.getField() != field) {
            throw new IllegalArgumentException("The merged tag needs an active type in the chosen field");
        }
        if (field != first.getType().getField() && (field == TagField.SUBTOPIC || first.getType().getField() == TagField.SUBTOPIC)) {
            throw new IllegalArgumentException("Tags cannot be moved into or out of the subtopic field");
        }
        if (tagRepository.existsByParent_IdIn(distinct)) {
            throw new IllegalArgumentException("Tags that have subtopics cannot be merged");
        }
        String normalized = normalize(cleanName);
        // Never demote an approved tag: prefer approved candidates, then a tag already named like the result
        List<ZitounaTag> candidates = tags.stream().filter(tag -> tag.getStatus() == TagStatus.APPROVED).toList();
        if (candidates.isEmpty()) candidates = tags;
        ZitounaTag target = candidates.stream().filter(tag -> tag.getNormalizedName().equals(normalized))
                .findFirst().orElse(candidates.get(0));
        findExisting(cleanName, target.getParent()).filter(existing -> !distinct.contains(existing.getId())).ifPresent(existing -> {
            throw new IllegalArgumentException("A tag with this name already exists; include it in the merge");
        });

        List<String> aliases = new ArrayList<>();
        for (ZitounaTag tag : tags) {
            aliases.add(tag.getName());
            aliases.addAll(splitAliases(tag.getAliases()));
        }
        aliases.removeIf(alias -> normalize(alias).equals(normalized));
        for (ZitounaTag tag : tags) {
            if (tag == target) continue;
            tag.setStatus(TagStatus.REJECTED);
            tag.setDecisionReason("Merged into " + cleanName);
            tagRepository.save(tag);
        }
        target.setName(cleanName);
        target.setNormalizedName(normalized);
        target.setType(type);
        target.setAliases(joinAliases(aliases));
        return tagRepository.save(target);
    }

    private ZitounaTag requireValidParent(TagField field, Long parentId) {
        if (field != TagField.SUBTOPIC) {
            if (parentId != null) throw new IllegalArgumentException("Only subtopics can have a parent tag");
            return null;
        }
        if (parentId == null) throw new IllegalArgumentException("A subtopic must belong to a topic or subtopic");
        ZitounaTag parent = requireTag(parentId);
        if (parent.getStatus() != TagStatus.APPROVED) {
            throw new IllegalArgumentException("A subtopic must have an approved parent");
        }
        TagField parentField = parent.getType().getField();
        if (parentField == TagField.TOPIC) return parent;
        if (parentField == TagField.SUBTOPIC && parent.getParent() != null
                && parent.getParent().getType().getField() == TagField.TOPIC) return parent;
        throw new IllegalArgumentException("Only two subtopic levels are supported");
    }

    private void addIds(Set<ZitounaTag> target, List<Long> ids, TagField field) {
        for (Long id : safe(ids)) {
            target.add(resolveApproved(id, field, true));
        }
    }

    private ZitounaTag resolveApproved(Long id, TagField field, boolean failWhenMissing) {
        if (id == null) return null;
        ZitounaTag tag = tagRepository.findById(id).orElse(null);
        if (tag == null) {
            if (failWhenMissing) throw new EntityNotFoundException("Tag not found");
            return null;
        }
        if (tag.getStatus() == TagStatus.REJECTED) {
            if (failWhenMissing) throw new IllegalArgumentException("Tag is rejected");
            return null;
        }
        if (tag.getType().getField() != field) {
            if (failWhenMissing) {
                throw new IllegalArgumentException(tag.getName() + " is a " + tag.getType().getField().name().toLowerCase()
                        + " tag and cannot be used as " + field.name().toLowerCase());
            }
            return null;
        }
        return tag;
    }

    private Optional<ZitounaTag> findExisting(String name, ZitounaTag parent) {
        String normalized = normalize(name);
        return parent == null
                ? tagRepository.findByNormalizedNameAndParentIsNull(normalized)
                : tagRepository.findByNormalizedNameAndParent_Id(normalized, parent.getId());
    }

    private ZitounaTag requireTag(Long id) {
        return tagRepository.findById(id).orElseThrow(() -> new EntityNotFoundException("Tag not found"));
    }

    private TagTypeDefinition requireProposableType(Long typeId, TagField field) {
        TagTypeDefinition type = typeRepository.findById(typeId)
                .orElseThrow(() -> new EntityNotFoundException("Tag type not found"));
        if (!Boolean.TRUE.equals(type.getActive()) || type.getField() != field) {
            throw new IllegalArgumentException("A tag must be proposed with an active type in its field");
        }
        return type;
    }

    private TagTypeDefinition defaultType(TagField field) {
        return typeRepository.findByFieldAndActiveTrueOrderByNameAsc(field).stream().findFirst()
                .orElseThrow(() -> new IllegalStateException("No active tag type is configured for " + field));
    }

    private TagTypeDefinition saveType(String name, TagField field, int institutions, int programs) {
        return typeRepository.save(TagTypeDefinition.builder()
                .name(name)
                .field(field)
                .minimumInstitutions(institutions)
                .minimumPrograms(programs)
                .active(true)
                .build());
    }

    private void saveApprovedTag(String name, TagTypeDefinition type, ZitounaTag parent, String aliases) {
        tagRepository.save(ZitounaTag.builder()
                .name(name)
                .normalizedName(normalize(name))
                .type(type)
                .parent(parent)
                .status(TagStatus.APPROVED)
                .aliases(aliases)
                .build());
    }

    private ZitounaDtos.TagTypeResponse toResponse(TagTypeDefinition type) {
        return new ZitounaDtos.TagTypeResponse(type.getId(), type.getName(), type.getField(),
                type.getMinimumInstitutions(), type.getMinimumPrograms(), type.getActive(),
                splitAliases(type.getInstitutionLabels()));
    }

    /** Trimmed labels without blanks or commas (commas separate them in storage); null when none are left. */
    private String joinLabels(List<String> labels) {
        if (labels == null) return null;
        String joined = labels.stream().filter(Objects::nonNull)
                .map(label -> label.replace(",", " ").trim()).filter(label -> !label.isBlank())
                .limit(10).collect(Collectors.joining(","));
        return joined.isEmpty() ? null : joined;
    }

    private String normalize(String value) {
        String withoutAccents = Normalizer.normalize(value == null ? "" : value.trim(), Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "");
        return withoutAccents.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    }

    private String joinAliases(List<String> aliases) {
        if (aliases == null) return null;
        return aliases.stream().filter(Objects::nonNull).map(String::trim).filter(value -> !value.isBlank())
                .distinct().collect(Collectors.joining(","));
    }

    private List<String> splitAliases(String aliases) {
        if (aliases == null || aliases.isBlank()) return List.of();
        return Arrays.stream(aliases.split(",")).map(String::trim).filter(value -> !value.isBlank()).toList();
    }

    private int orZero(Integer value) {
        return value == null ? 0 : value;
    }

    private <T> List<T> safe(List<T> values) {
        return values == null ? List.of() : values;
    }

    private List<Long> filterInstitutionIds(List<Long> institutionIds, ZitounaTag home, ZitounaTag partner) {
        return safe(institutionIds).stream()
                .filter(id -> home == null || !id.equals(home.getId()))
                .filter(id -> partner == null || !id.equals(partner.getId()))
                .collect(Collectors.toList());
    }

    /** The applied tags, with the institutions in their chosen order (home is first, partner second). */
    public record AppliedTags(Set<ZitounaTag> tags, List<ZitounaTag> institutionOrder) {
        public ZitounaTag homeInstitution() {
            return institutionOrder.isEmpty() ? null : institutionOrder.get(0);
        }

        public ZitounaTag partnerInstitution() {
            return institutionOrder.size() < 2 ? null : institutionOrder.get(1);
        }
    }
}
