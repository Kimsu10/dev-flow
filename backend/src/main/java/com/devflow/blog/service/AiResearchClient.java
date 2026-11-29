package com.devflow.blog.service;

import com.devflow.blog.dto.AiDraftDtos.Research;

public interface AiResearchClient {
    Research research(String question);
    default Research researchTrial(String question) { throw new UnsupportedOperationException("Trial model must be explicitly configured"); }
    default Research researchTrialWithImage(String question) { throw new UnsupportedOperationException("Trial image authoring must be explicitly configured"); }
    // Null means the model chose a text-only answer. No keyword-based image inference.
    default String planTrialImage(String question) { throw new UnsupportedOperationException("Trial image planning must be explicitly configured"); }
}
