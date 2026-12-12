package com.vsnt.user.services;

import com.vsnt.user.entities.Organisation;
import com.vsnt.user.entities.User;
import com.vsnt.user.repositories.OrganisationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class OrganisationServiceTest {
    private OrganisationRepository organisationRepository;
    private UserService userService;
    private OrganisationService organisationService;

    @BeforeEach
    void setUp() {
        organisationRepository = mock(OrganisationRepository.class);
        userService = mock(UserService.class);
        organisationService = new OrganisationService(organisationRepository, userService);
    }

    @Test
    void createsDefaultOrganisationForExistingUserWithoutOne() {
        String userId = "user-123";
        User admin = new User();
        admin.setId(userId);
        admin.setUsername("new-user");

        when(organisationRepository.findByAdmin_Id(userId)).thenReturn(Optional.empty());
        when(userService.getUserDetails(userId)).thenReturn(admin);
        when(organisationRepository.save(any(Organisation.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        Organisation organisation = organisationService.findOrCreateByAdmin(userId);

        assertEquals("new-user", organisation.getName());
        assertSame(admin, organisation.getAdmin());
        verify(organisationRepository).save(any(Organisation.class));
    }

    @Test
    void returnsExistingOrganisationWithoutCreatingAnother() {
        String userId = "user-123";
        Organisation existing = new Organisation();
        when(organisationRepository.findByAdmin_Id(userId)).thenReturn(Optional.of(existing));

        Organisation organisation = organisationService.findOrCreateByAdmin(userId);

        assertSame(existing, organisation);
        verify(organisationRepository, never()).save(any(Organisation.class));
        verifyNoInteractions(userService);
    }
}
