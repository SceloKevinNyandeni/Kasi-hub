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
    @Generated
    private UUID userId;
    private String fullName;
    private String phoneNumber;
    private String email;
    private String hashedPassword;
    private Role userRole;
    private Instant createdAt;
}

