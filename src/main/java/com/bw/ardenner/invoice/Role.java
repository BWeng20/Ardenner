package com.bw.ardenner.invoice;

import com.bw.ardenner.I18n;

/**
 * Role of a party in an invoice. Each entry of a list of parties says in which roles it is offered (see
 * {@link Party#hasRole(Role)}).
 */
public enum Role {
    SELLER,
    BUYER;

    /**
     * The name of the role in the language of the user.
     */
    public String title() {
        return I18n.t("ui.invoice.role." + name().toLowerCase(java.util.Locale.ROOT));
    }
}
