package com.dev.backend.user;

import com.dev.backend.auth.PasswordHasher;
import com.dev.backend.error.InvalidInputException;
import com.dev.backend.organization.Organization;
import com.dev.backend.repository.UserRepo;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class UserCreationHashingTest {
    private final UserRepo users = mock(UserRepo.class);
    private final EntityManager entities = mock(EntityManager.class);
    private final UserController controller = new UserController(users, entities);
    private final User actor = new User(1L, "Eng", "Ineer", "eng@example.com", null, null, null,
            UserRole.CYBERSECURITY_ENGINEER, new Organization(1L));

    @Test
    @SuppressWarnings("unchecked")
    void assignsNextIdAndStoresAVerifiableHashNotThePlainPassword() {
        TypedQuery<Long> maxIdQuery = mock(TypedQuery.class);
        when(maxIdQuery.getSingleResult()).thenReturn(7L);
        when(entities.createQuery(anyString(), eq(Long.class))).thenReturn(maxIdQuery);
        UserController.NewUser request = new UserController.NewUser("New", "User",
                "new@example.com", "s3cret-pass", UserRole.EMPLOYEE);

        controller.createUser(request, actor);

        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(entities).persist(saved.capture());
        assertEquals(8L, saved.getValue().getId(), "ID should be max(id)+1, assigned by the server");
        String storedHash = saved.getValue().getPasswordHash();
        assertNotNull(storedHash);
        assertNotEquals("s3cret-pass", storedHash);
        assertTrue(new PasswordHasher().verify("s3cret-pass".toCharArray(), storedHash),
                "The stored hash must verify against the submitted password");
    }

    @Test
    void rejectsBlankPassword() {
        UserController.NewUser request = new UserController.NewUser("New", "User",
                "new@example.com", "  ", UserRole.EMPLOYEE);
        assertThrows(InvalidInputException.class, () -> controller.createUser(request, actor));
        verify(entities, never()).persist(any());
    }
}
