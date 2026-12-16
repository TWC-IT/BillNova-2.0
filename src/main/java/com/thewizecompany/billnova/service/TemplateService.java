package com.thewizecompany.billnova.service;

import com.thewizecompany.billnova.dto.CreateTemplateRequest;
import com.thewizecompany.billnova.dto.TemplateResponse;
import com.thewizecompany.billnova.dto.UpdateTemplateRequest;
import com.thewizecompany.billnova.entity.Template;
import com.thewizecompany.billnova.exception.DuplicateResourceException;
import com.thewizecompany.billnova.exception.ResourceNotFoundException;
import com.thewizecompany.billnova.repository.TemplateRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class TemplateService {

    private final TemplateRepository templateRepository;

    @Transactional
    public TemplateResponse create(CreateTemplateRequest request) {
        String name = request.getTemplateName().trim();
        if (templateRepository.existsByIsDeletedFalseAndNameIgnoreCase(name)){
            throw new DuplicateResourceException("Template already exists");
        }

        if(request.isSetAsDefault()){
            templateRepository.demoteCurrentDefault();
        }

        Template template = Template.builder()
                .name(name)
                .content(request.getContent())
                .isDefault(request.isSetAsDefault())
                .build();

        Template saved = templateRepository.save(template);
        return toResponse(saved, true);
    }

    @Transactional
    public TemplateResponse update(UUID id, UpdateTemplateRequest request) {
        Template template = templateRepository.findByIdAndIsDeletedFalse(id)
                .orElseThrow(() -> new ResourceNotFoundException("Template", id.toString()));

        String newName = null;
        if (request.getTemplateName() != null && !request.getTemplateName().isBlank()) {
            newName = request.getTemplateName().trim();
            boolean renamed = !newName.equalsIgnoreCase(template.getName());
            if (renamed && templateRepository.existsByIsDeletedFalseAndNameIgnoreCase(newName)) {
                throw new DuplicateResourceException("Template already exists");
            }
        }

        boolean makeDefault = request.isDefault() && !template.isDefault();
        if (makeDefault) {
            // clearAutomatically=true detaches everything loaded so far, so reload before modifying.
            templateRepository.demoteCurrentDefault();
            template = templateRepository.findByIdAndIsDeletedFalse(id)
                    .orElseThrow(() -> new ResourceNotFoundException("Template", id.toString()));
            template.setDefault(true);
        }
        if (newName != null) {
            template.setName(newName);
        }
        if (request.getContent() != null && !request.getContent().isBlank()) {
            // Never change the case: the content is a Thymeleaf template and variable names are case-sensitive.
            template.setContent(request.getContent());
        }

        Template saved = templateRepository.save(template);
        return toResponse(saved, true);
    }

    @Transactional
    public void delete(UUID id) {
        Template template = templateRepository.findByIdAndIsDeletedFalse(id)
                .orElseThrow(() -> new ResourceNotFoundException("Template", id.toString()));
        template.markDeleted();
        templateRepository.save(template);
    }

    @Transactional(readOnly = true)
    public List<TemplateResponse> getAll() {
        return templateRepository.findAllByIsDeletedFalse().stream()
                .map(template -> toResponse(template, false))
                .toList();
    }

    private TemplateResponse toResponse(Template template, boolean withContent) {
        return TemplateResponse.builder()
                .id(template.getId())
                .name(template.getName())
                .isDefault(template.isDefault())
                .content(withContent ? template.getContent() : null)
                .build();
    }
}
