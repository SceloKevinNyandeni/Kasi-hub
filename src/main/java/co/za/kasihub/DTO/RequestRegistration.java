package co.za.kasihub.DTO;

import co.za.kasihub.Domain.Role;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class RequestRegistration {
    private String fullName;
    private String phoneNumber;
    private String email;
    private String Password;
    private Role userRole;


}
