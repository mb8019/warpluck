package io.github.mb8019.warpluck.api;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import io.github.mb8019.warpluck.ai.CommentService;
import io.github.mb8019.warpluck.ai.GeneratedComment;
import io.github.mb8019.warpluck.analysis.LuckSummary;

@RestController
public class CommentController {

    private final CommentService commentService;

    public CommentController(CommentService commentService) {
        this.commentService = commentService;
    }

    @PostMapping("/api/comment")
    public GeneratedComment comment(@Valid @RequestBody LuckSummary summary, HttpServletRequest request) {
        return commentService.comment(summary, request.getRemoteAddr());
    }
}
