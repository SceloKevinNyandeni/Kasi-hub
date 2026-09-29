package co.za.kasihub.Service;

import co.za.kasihub.Domain.Role;

public interface IService <T, ID> {
    T create(T entity);
    T read(ID id);
    T read(Role role);
    T update(T entity);
    void delete(ID id);
}
