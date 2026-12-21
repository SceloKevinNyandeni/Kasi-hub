package co.za.kasihub.Domain;

import jakarta.persistence.*;
import jakarta.persistence.Table;
import lombok.Generated;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.*;

@Entity
@Table(name = "users")
@Getter
@Setter
public class User {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "user_id", updatable = false, nullable = false)
    private UUID userId;

    private String fullName;
    private String phoneNumber;

    @Column(unique = true, nullable = false)
    private String email;

    private String hashedPassword;

    @Enumerated(EnumType.ORDINAL)
    private Role userRole;

    @Column(name = "avatar_id", length = 64)
    private String avatarId;

    @Column(name = "avatar_name", length = 30)
    private String avatarName;

    private Instant createdAt;
}

