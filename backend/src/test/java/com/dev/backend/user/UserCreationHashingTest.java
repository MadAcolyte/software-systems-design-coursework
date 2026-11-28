package com.dev.backend.user;

import com.dev.backend.auth.PasswordHasher;
import com.dev.backend.error.InvalidInputException;
import com.dev.backend.organization.Organization;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class UserCreationHashingTest {
    private final UserRepo users = mock(UserRepo.class);
    private final UserService service = new UserService(users);
    private final Organization organization = new Organization(1L);
    private final User actor = new User(1L, "Eng", "Ineer", "eng@example.com", null, null, null,
            UserRole.CYBERSECURITY_ENGINEER, organization);

    @Test
    void leavesIdToTheDatabaseAndStoresAVerifiableHashNotThePlainPassword() {
        when(users.save(any(User.class))).thenAnswer(call -> call.getArgument(0));
        NewUser request = new NewUser("New", "User", "new@example.com", "s3cret-pass", UserRole.EMPLOYEE);

        service.create(request, actor);

        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(users).save(saved.capture());
        assertNull(saved.getValue().getId(), "The database sequence assigns the ID, not the server code");
        assertEquals(organization, saved.getValue().getOrganization());
        String storedHash = saved.getValue().getPasswordHash();
        assertNotNull(storedHash);
        assertNotEquals("s3cret-pass", storedHash);
        assertTrue(new PasswordHasher().verify("s3cret-pass".toCharArray(), storedHash),
                "The stored hash must verify against the submitted password");
    }

    @Test
    void rejectsBlankPassword() {
        NewUser request = new NewUser("New", "User", "new@example.com", "  ", UserRole.EMPLOYEE);
        assertThrows(InvalidInputException.class, () -> service.create(request, actor));
        verify(users, never()).save(any());
    }

    @Test
    void rejectsMissingRole() {
        NewUser request = new NewUser("New", "User", "new@example.com", "s3cret-pass", null);
        assertThrows(InvalidInputException.class, () -> service.create(request, actor));
        verify(users, never()).save(any());
    }
}
