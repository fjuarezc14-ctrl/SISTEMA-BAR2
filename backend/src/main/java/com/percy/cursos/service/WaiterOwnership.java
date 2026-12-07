package com.percy.cursos.service;

import org.springframework.security.access.AccessDeniedException;
import com.percy.cursos.model.Pedido;
import com.percy.cursos.model.Usuario;

final class WaiterOwnership {
    private WaiterOwnership() {}

    static void require(Usuario operator, Integer ownerId) {
        if ("ROLE_MESERO".equals(operator.getRol()) && !operator.getId().equals(ownerId)) {
            throw new AccessDeniedException("Esta mesa no está asignada a tu usuario.");
        }
    }

    static void requireOrder(Usuario operator, Pedido order) {
        Usuario owner = order.getTableSession() == null ? order.getUsuario() : order.getTableSession().getAssignedWaiter();
        require(operator, owner == null ? null : owner.getId());
    }
}
