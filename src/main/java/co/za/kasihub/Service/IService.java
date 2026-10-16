package co.za.kasihub.Service;

import co.za.kasihub.Domain.Role;

import java.util.List;

public interface IService <T, ID> {
    T create(T entity);
    T read(ID id);
    T update(T entity);
    void delete(ID id);
    List<T> getAll();
}
