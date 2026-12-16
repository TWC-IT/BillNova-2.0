package com.thewizecompany.billnova.service;

import com.thewizecompany.billnova.dto.CreateTemplateRequest;
import com.thewizecompany.billnova.dto.TemplateResponse;
import com.thewizecompany.billnova.dto.UpdateTemplateRequest;
import com.thewizecompany.billnova.entity.Template;
import com.thewizecompany.billnova.exception.DuplicateResourceException;
import com.thewizecompany.billnova.exception.ResourceNotFoundException;
import com.thewizecompany.billnova.repository.TemplateRepository;
import com.thewizecompany.billnova.support.TestData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class TemplateServiceTest {

    private static final String HTML = "<html xmlns:th=\"http://www.thymeleaf.org\"><body th:text=\"${clientName}\"/></html>";

    @Mock TemplateRepository templateRepository;
    @InjectMocks TemplateService service;

    private Template template;

    @BeforeEach
    void setUp() {
        template = TestData.withId(Template.builder().name("Classic").content(HTML).isDefault(false).build());
        when(templateRepository.findByIdAndIsDeletedFalse(template.getId())).thenReturn(Optional.of(template));
        when(templateRepository.save(any(Template.class))).thenAnswer(i -> i.getArgument(0));
    }

    private CreateTemplateRequest create(String name, boolean asDefault) {
        CreateTemplateRequest r = new CreateTemplateRequest();
        r.setTemplateName(name);
        r.setContent(HTML);
        r.setSetAsDefault(asDefault);
        return r;
    }

    @Test
    void createKeepsContentExactlyAsSent() {
        TemplateResponse response = service.create(create("  Modern ", false));

        assertThat(response.getContent()).isEqualTo(HTML);
        assertThat(response.getName()).isEqualTo("Modern");
        verify(templateRepository, never()).demoteCurrentDefault();
    }

    @Test
    void createAsDefaultDemotesPreviousDefault() {
        TemplateResponse response = service.create(create("Modern", true));
        verify(templateRepository).demoteCurrentDefault();
        assertThat(response.isDefault()).isTrue();
    }

    @Test
    void createRejectsDuplicateName() {
        when(templateRepository.existsByIsDeletedFalseAndNameIgnoreCase("Modern")).thenReturn(true);
        assertThatThrownBy(() -> service.create(create("Modern", false))).isInstanceOf(DuplicateResourceException.class);
    }

    @Test
    void updateDoesNotLowerCaseThymeleafExpressions() {
        // Regression: content was lower-cased so ${clientName} became ${clientname} and rendered blank.
        UpdateTemplateRequest r = new UpdateTemplateRequest();
        r.setContent(HTML);

        TemplateResponse response = service.update(template.getId(), r);

        assertThat(response.getContent()).contains("${clientName}");
    }

    @Test
    void updateWithOnlyAFieldDoesNotNpe() {
        // Regression: request.getContent().isBlank() threw NPE when content was omitted.
        UpdateTemplateRequest r = new UpdateTemplateRequest();
        r.setTemplateName("Renamed");

        TemplateResponse response = service.update(template.getId(), r);

        assertThat(response.getName()).isEqualTo("Renamed");
        assertThat(template.getContent()).isEqualTo(HTML);
    }

    @Test
    void renamingToItsOwnNameIsNotADuplicate() {
        when(templateRepository.existsByIsDeletedFalseAndNameIgnoreCase("classic")).thenReturn(true);
        UpdateTemplateRequest r = new UpdateTemplateRequest();
        r.setTemplateName("classic");

        assertThat(service.update(template.getId(), r).getName()).isEqualTo("classic");
    }

    @Test
    void renamingToAnotherTemplatesNameIsRejected() {
        when(templateRepository.existsByIsDeletedFalseAndNameIgnoreCase("Other")).thenReturn(true);
        UpdateTemplateRequest r = new UpdateTemplateRequest();
        r.setTemplateName("Other");
        assertThatThrownBy(() -> service.update(template.getId(), r)).isInstanceOf(DuplicateResourceException.class);
    }

    @Test
    void makingTemplateDefaultDemotesOthersAndKeepsEdits() {
        UpdateTemplateRequest r = new UpdateTemplateRequest();
        r.setTemplateName("Renamed");
        r.setDefault(true);

        TemplateResponse response = service.update(template.getId(), r);

        verify(templateRepository).demoteCurrentDefault();
        assertThat(response.isDefault()).isTrue();
        assertThat(response.getName()).isEqualTo("Renamed");
    }

    @Test
    void updateUnknownTemplateIs404() {
        assertThatThrownBy(() -> service.update(UUID.randomUUID(), new UpdateTemplateRequest()))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void deleteSoftDeletes() {
        service.delete(template.getId());
        assertThat(template.isDeleted()).isTrue();
    }

    @Test
    void getAllOmitsContent() {
        when(templateRepository.findAllByIsDeletedFalse()).thenReturn(List.of(template));
        List<TemplateResponse> all = service.getAll();
        assertThat(all).hasSize(1);
        assertThat(all.get(0).getContent()).isNull();
    }
}
