package com.harf29.commerce.support;

import com.harf29.commerce.staff.StaffPrincipal;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/admin")
public class SupportAdminController {
    private final CustomerTimelineService timeline;
    private final SupportNoteService notes;
    private final CannedReplyService replies;
    private final SupportMessageService messages;

    public SupportAdminController(
        CustomerTimelineService timeline, SupportNoteService notes,
        CannedReplyService replies, SupportMessageService messages
    ) {
        this.timeline = timeline;
        this.notes = notes;
        this.replies = replies;
        this.messages = messages;
    }

    @GetMapping("/members/{accountId}/timeline")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','SUPPORT')")
    public CustomerTimelineService.Page timeline(
        @PathVariable long accountId,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "25") int size
    ) {
        return timeline.timeline(accountId, page, size);
    }

    @GetMapping("/members/{accountId}/support-notes")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','SUPPORT')")
    public List<SupportNoteService.Note> notes(
        @AuthenticationPrincipal StaffPrincipal principal, @PathVariable long accountId
    ) {
        return notes.list(accountId, principal.staffId());
    }

    @PostMapping("/members/{accountId}/support-notes")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','SUPPORT')")
    @ResponseStatus(HttpStatus.CREATED)
    public SupportNoteService.Note addNote(
        @AuthenticationPrincipal StaffPrincipal principal, @PathVariable long accountId,
        @RequestBody SupportNoteService.CreateInput input
    ) {
        return notes.create(accountId, principal.staffId(), input);
    }

    @PatchMapping("/support-notes/{noteId}")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','SUPPORT')")
    public SupportNoteService.Note editNote(
        @AuthenticationPrincipal StaffPrincipal principal, @PathVariable long noteId,
        @RequestBody SupportNoteService.EditInput input
    ) {
        return notes.edit(noteId, principal.staffId(), input);
    }

    @DeleteMapping("/support-notes/{noteId}")
    @PreAuthorize("hasRole('ADMIN')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteNote(@AuthenticationPrincipal StaffPrincipal principal, @PathVariable long noteId) {
        notes.delete(noteId, principal.staffId());
    }

    @GetMapping("/support/canned-replies")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','SUPPORT')")
    public List<CannedReplyService.Reply> cannedReplies(@AuthenticationPrincipal StaffPrincipal principal) {
        // SUPPORT can only use active templates; managers also see inactive ones.
        boolean manager = principal.roles().contains("ADMIN") || principal.roles().contains("MANAGEMENT");
        return replies.list(manager);
    }

    @PostMapping("/support/canned-replies")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT')")
    @ResponseStatus(HttpStatus.CREATED)
    public CannedReplyService.Reply createReply(
        @AuthenticationPrincipal StaffPrincipal principal, @RequestBody CannedReplyService.Input input
    ) {
        return replies.create(principal.staffId(), input);
    }

    @PutMapping("/support/canned-replies/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT')")
    public CannedReplyService.Reply updateReply(
        @AuthenticationPrincipal StaffPrincipal principal, @PathVariable long id,
        @RequestBody CannedReplyService.Input input
    ) {
        return replies.update(id, principal.staffId(), input);
    }

    @DeleteMapping("/support/canned-replies/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteReply(@AuthenticationPrincipal StaffPrincipal principal, @PathVariable long id) {
        replies.delete(id, principal.staffId());
    }

    @PostMapping("/support/canned-replies/{id}/render")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','SUPPORT')")
    public CannedReplyService.Rendered render(
        @AuthenticationPrincipal StaffPrincipal principal, @PathVariable long id,
        @RequestBody CannedReplyService.RenderInput input
    ) {
        CannedReplyService.RenderInput safe = input == null ? new CannedReplyService.RenderInput(null, null) : input;
        return replies.render(id, principal.staffId(), safe.accountId(), safe.orderKey());
    }

    @PostMapping("/members/{accountId}/support-messages")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','SUPPORT')")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public SupportMessageService.Queued queueMessage(
        @AuthenticationPrincipal StaffPrincipal principal, @PathVariable long accountId,
        @RequestBody SupportMessageService.Input input
    ) {
        return messages.enqueue(accountId, principal.staffId(), input);
    }

    @RestControllerAdvice(assignableTypes = SupportAdminController.class)
    static class Errors {
        @ExceptionHandler(ResponseStatusException.class)
        ResponseEntity<Map<String, String>> domain(ResponseStatusException error) {
            return ResponseEntity.status(error.getStatusCode())
                .body(Map.of("error", error.getReason() == null ? "İşlem yapılamadı." : error.getReason()));
        }
    }
}
