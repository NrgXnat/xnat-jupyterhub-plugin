package org.nrg.xnatx.plugins.jupyterhub.models;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * An XNAT alias token: the alias is the user name and the secret the password for XNAT clients.
 * {@code expires} is when XNAT stops accepting it, as an ISO 8601 instant.
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class XnatToken {
    private String alias;
    private String secret;
    private String expires;
}
