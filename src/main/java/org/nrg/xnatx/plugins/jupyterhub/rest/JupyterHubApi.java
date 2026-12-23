package org.nrg.xnatx.plugins.jupyterhub.rest;

import io.swagger.annotations.*;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.nrg.framework.annotations.XapiRestController;
import org.nrg.xapi.exceptions.DataFormatException;
import org.nrg.xapi.exceptions.InsufficientPrivilegesException;
import org.nrg.xapi.exceptions.NotFoundException;
import org.nrg.xapi.rest.AbstractXapiRestController;
import org.nrg.xapi.rest.AuthorizedRoles;
import org.nrg.xapi.rest.Username;
import org.nrg.xapi.rest.XapiRequestMapping;
import org.nrg.xdat.om.base.BaseXnatExperimentdata;
import org.nrg.xdat.security.helpers.AccessLevel;
import org.nrg.xdat.security.services.RoleHolder;
import org.nrg.xdat.security.services.UserManagementServiceI;
import org.nrg.xdat.security.user.exceptions.UserInitException;
import org.nrg.xdat.security.user.exceptions.UserNotFoundException;
import org.nrg.xft.exception.DBPoolException;
import org.nrg.xft.security.UserI;
import org.nrg.xnat.exceptions.InvalidArchiveStructure;
import org.nrg.xnat.tracking.entities.EventTrackingData;
import org.nrg.xnat.tracking.services.EventTrackingDataHibernateService;
import org.nrg.xnatx.plugins.jupyterhub.client.models.Hub;
import org.nrg.xnatx.plugins.jupyterhub.client.models.Server;
import org.nrg.xnatx.plugins.jupyterhub.client.models.Token;
import org.nrg.xnatx.plugins.jupyterhub.client.models.User;
import org.nrg.xnatx.plugins.jupyterhub.models.ServerStartRequest;
import org.nrg.xnatx.plugins.jupyterhub.models.XnatToken;
import org.nrg.xnatx.plugins.jupyterhub.models.XnatUserOptions;
import org.nrg.xnatx.plugins.jupyterhub.models.docker.Mount;
import org.nrg.xnatx.plugins.jupyterhub.preferences.JupyterHubPreferences;
import org.nrg.xnatx.plugins.jupyterhub.services.JupyterHubService;
import org.nrg.xnatx.plugins.jupyterhub.services.UserOptionsService;
import org.nrg.xnatx.plugins.jupyterhub.utils.RoleUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;

import java.io.IOException;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import static org.springframework.http.MediaType.APPLICATION_JSON_VALUE;
import static org.springframework.web.bind.annotation.RequestMethod.*;

@Api("JupyterHub Plugin API")
@XapiRestController
@RequestMapping("/jupyterhub")
@Slf4j
public class JupyterHubApi extends AbstractXapiRestController {

    private static final Pattern SERVER_NAME = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$");

    private final JupyterHubService jupyterHubService;
    private final UserOptionsService jupyterHubUserOptionsService;
    private final EventTrackingDataHibernateService eventTrackingDataHibernateService;
    private final JupyterHubPreferences jupyterHubPreferences;
    private final RoleHolder roleHolder;

    @Autowired
    public JupyterHubApi(final UserManagementServiceI userManagementService,
                         final RoleHolder roleHolder,
                         final JupyterHubService jupyterHubService,
                         final UserOptionsService jupyterHubUserOptionsService,
                         final EventTrackingDataHibernateService eventTrackingDataHibernateService,
                         final JupyterHubPreferences jupyterHubPreferences) {
        super(userManagementService, roleHolder);
        this.roleHolder = roleHolder;
        this.jupyterHubService = jupyterHubService;
        this.jupyterHubUserOptionsService = jupyterHubUserOptionsService;
        this.eventTrackingDataHibernateService = eventTrackingDataHibernateService;
        this.jupyterHubPreferences = jupyterHubPreferences;
    }

    @ApiOperation(value = "Get the JupyterHub version.", response = Hub.class)
    @ApiResponses({@ApiResponse(code = 200, message = "JupyterHub version successfully retrieved."),
                   @ApiResponse(code = 401, message = "Must be authenticated to access the XNAT REST API."),
                   @ApiResponse(code = 403, message = "Not authorized."),
                   @ApiResponse(code = 500, message = "Unexpected error")})
    @XapiRequestMapping(value = "/version", produces = APPLICATION_JSON_VALUE, method = GET, restrictTo = AccessLevel.Authenticated)
    public Hub getVersion() {
        return jupyterHubService.getVersion();
    }

    @ApiOperation(value = "Get detailed information about JupyterHub",
                  notes = "Detailed JupyterHub information, including Python version, JupyterHub's version and " +
                          "executable path, and which Authenticator and Spawner are active.",
                  response = Hub.class)
    @ApiResponses({@ApiResponse(code = 200, message = "JupyterHub information successfully retrieved."),
                   @ApiResponse(code = 401, message = "Must be authenticated to access the XNAT REST API."),
                   @ApiResponse(code = 403, message = "Not authorized."),
                   @ApiResponse(code = 500, message = "Unexpected error")})
    @XapiRequestMapping(value = "/info", produces = APPLICATION_JSON_VALUE, method = GET, restrictTo = AccessLevel.Admin)
    public Hub getInfo() {
        return jupyterHubService.getInfo();
    }

    @ApiOperation(value = "Get a JupyterHub user by name.", response = User.class)
    @ApiResponses({@ApiResponse(code = 200, message = "User found."),
                   @ApiResponse(code = 401, message = "Must be authenticated to access the XNAT REST API."),
                   @ApiResponse(code = 403, message = "Not authorized."),
                   @ApiResponse(code = 500, message = "Unexpected error")})
    @XapiRequestMapping(value = "/users/{username}", method = GET, produces = APPLICATION_JSON_VALUE, restrictTo = AccessLevel.User)
    public User getUser(@ApiParam(value = "username", required = true) @PathVariable @Username final String username) throws NotFoundException, UserNotFoundException, UserInitException {
        return jupyterHubService.getUser(getUserI(username)).orElseThrow(() -> new NotFoundException("No user with name " + username + "exists on JupyterHub."));
    }

    @ApiOperation(value = "Get all the users on JupyterHub.", notes = "All users and their active servers will be returned.", response = User.class, responseContainer = "List")
    @ApiResponses({@ApiResponse(code = 200, message = "Users found."),
                   @ApiResponse(code = 401, message = "Must be authenticated to access the XNAT REST API."),
                   @ApiResponse(code = 403, message = "Not authorized."),
                   @ApiResponse(code = 500, message = "Unexpected error")})
    @XapiRequestMapping(value = "/users", method = GET, produces = APPLICATION_JSON_VALUE, restrictTo = AccessLevel.Admin)
    public List<User> getUsers() {
        return jupyterHubService.getUsers();
    }

    @ApiOperation(value = "Create a single user on JupyterHub")
    @ApiResponses({@ApiResponse(code = 200, message = "The user has been created"),
                   @ApiResponse(code = 401, message = "Must be authenticated to access the XNAT REST API."),
                   @ApiResponse(code = 403, message = "Not authorized."),
                   @ApiResponse(code = 500, message = "Unexpected error")})
    @XapiRequestMapping(value = "/users/{username}", method = POST, restrictTo = AccessLevel.User)
    public void createUser(@ApiParam(value = "username", required = true) @PathVariable("username") @Username final String username) throws UserNotFoundException, UserInitException {
        jupyterHubService.createUser(getUserI(username));
    }

    @ApiOperation(value = "Get Jupyter Server details for a user.")
    @ApiResponses({@ApiResponse(code = 200, message = "Server found."),
                   @ApiResponse(code = 401, message = "Must be authenticated to access the XNAT REST API."),
                   @ApiResponse(code = 403, message = "Not authorized."),
                   @ApiResponse(code = 500, message = "Unexpected error")})
    @XapiRequestMapping(value = "/users/{username}/server", method = GET, produces = APPLICATION_JSON_VALUE, restrictTo = AccessLevel.User)
    public Server getServer(@ApiParam(value = "username", required = true) @PathVariable @Username final String username) throws UserNotFoundException, UserInitException {
        return jupyterHubService.getServer(getUserI(username)).orElse(null);
    }

    @ApiOperation(value = "Get Jupyter Server details for a user.")
    @ApiResponses({@ApiResponse(code = 200, message = "Server found."),
                   @ApiResponse(code = 401, message = "Must be authenticated to access the XNAT REST API."),
                   @ApiResponse(code = 403, message = "Not authorized."),
                   @ApiResponse(code = 500, message = "Unexpected error")})
    @XapiRequestMapping(value = "/users/{username}/server/{servername}", method = GET, produces = APPLICATION_JSON_VALUE, restrictTo = AccessLevel.User)
    public Server getNamedServer(@ApiParam(value = "username", required = true) @PathVariable @Username final String username,
                                 @ApiParam(value = "servername", required = true) @PathVariable final String servername) throws UserNotFoundException, UserInitException {
        return jupyterHubService.getServer(getUserI(username), servername).orElse(null);
    }

    @ApiOperation(value = "Starts a Jupyter server for the user",
                  notes = "Use the Event Tracking API to track progress.")
    @ApiResponses({@ApiResponse(code = 200, message = "Jupyter server successfully started"),
                   @ApiResponse(code = 401, message = "Must be authenticated to access the XNAT REST API."),
                   @ApiResponse(code = 403, message = "Not authorized."),
                   @ApiResponse(code = 500, message = "Unexpected error")})
    @XapiRequestMapping(value = "/users/{username}/server", method = POST, restrictTo = AccessLevel.User)
    public void startServer(@ApiParam(value = "username", required = true) @PathVariable("username") @Username final String username,
                            @RequestBody final ServerStartRequest serverStartRequest) throws InsufficientPrivilegesException {
        final UserI user = getSessionUser();

        // Dashboards can be started by any user, Notebooks can only be started by authorized users
        if (isNotDashboard(serverStartRequest)) {
            checkJupyterAuthorization(user);
        }

        jupyterHubService.startServer(user, serverStartRequest);
    }


    @ApiOperation(value = "Starts a Jupyter server for the user",
                  notes = "Use the Event Tracking API to track progress.")
    @ApiResponses({@ApiResponse(code = 200, message = "Jupyter server successfully started"),
                   @ApiResponse(code = 401, message = "Must be authenticated to access the XNAT REST API."),
                   @ApiResponse(code = 403, message = "Not authorized."),
                   @ApiResponse(code = 500, message = "Unexpected error")})
    @XapiRequestMapping(value = "/users/{username}/server/{servername}", method = POST, restrictTo = AccessLevel.User)
    public void startNamedServer(@ApiParam(value = "username", required = true) @PathVariable("username") @Username final String username,
                                 @ApiParam(value = "servername", required = true) @PathVariable("servername") final String servername,
                                 @RequestBody final ServerStartRequest serverStartRequest) throws InsufficientPrivilegesException {
        if (!StringUtils.equals(servername, serverStartRequest.getServername())) {
            throw new IllegalArgumentException("Server name in path does not match server name in request body.");
        }

        final UserI user = getSessionUser();

        // Dashboards can be started by any user, Notebooks can only be started by authorized users
        if (isNotDashboard(serverStartRequest)) {
            checkJupyterAuthorization(user);
        }

        jupyterHubService.startServer(user, serverStartRequest);
    }

    @ApiOperation(value = "Returns the last known user options for the default server", response = XnatUserOptions.class)
    @ApiResponses({@ApiResponse(code = 200, message = "Successfully retrieved user options."),
                   @ApiResponse(code = 401, message = "Must be authenticated to access the XNAT REST API."),
                   @ApiResponse(code = 403, message = "Not authorized to access site configuration properties."),
                   @ApiResponse(code = 500, message = "Unexpected error")})
    @AuthorizedRoles({"JupyterHub", "Administrator"})
    @XapiRequestMapping(value = "/users/{username}/server/user-options", produces = APPLICATION_JSON_VALUE, method = GET, restrictTo = AccessLevel.Role)
    public XnatUserOptions getUserOptions(@ApiParam(value = "username", required = true) @PathVariable("username") @Username final String username) throws UserNotFoundException, UserInitException, NotFoundException {
        UserI user = getUserManagementService().getUser(username);
        return jupyterHubUserOptionsService.retrieveUserOptions(user).orElseThrow(() -> new NotFoundException("Jupyter server configuration not found."));
    }

    @ApiOperation(value = "Returns the last known user options for the named server",
                  response = XnatUserOptions.class)
    @ApiResponses({@ApiResponse(code = 200, message = "Successfully retrieved user options."),
                   @ApiResponse(code = 401, message = "Must be authenticated to access the XNAT REST API."),
                   @ApiResponse(code = 403, message = "Not authorized to access site configuration properties."),
                   @ApiResponse(code = 500, message = "Unexpected error")})
    @AuthorizedRoles({"JupyterHub", "Administrator"})
    @XapiRequestMapping(value = "/users/{username}/server/{servername}/user-options", produces = APPLICATION_JSON_VALUE, method = GET, restrictTo = AccessLevel.Role)
    public XnatUserOptions getUserOptions(@ApiParam(value = "username", required = true) @PathVariable("username") @Username final String username,
                                          @ApiParam(value = "servername", required = true) @PathVariable("servername") @Username final String servername) throws UserNotFoundException, UserInitException, NotFoundException {
        UserI user = getUserManagementService().getUser(username);
        return jupyterHubUserOptionsService.retrieveUserOptions(user, servername).orElseThrow(() -> new NotFoundException("User options not found."));
    }

    private static final String MOUNTS_NOTES = "For a JupyterHub that starts servers itself; XNAT's own Jupyter launch does not use this. "
                                               + "Mounts only: no image, hardware, or environment. Projects with shared data are mounted from a directory of links, "
                                               + "made on the first call and reused until the mounts are deleted. Changes to the user's access apply after a delete and a new put.";

    @ApiOperation(value = "Makes read-only data mounts of every project a user can read, for the user's default server.",
                  notes = MOUNTS_NOTES, response = Mount.class, responseContainer = "List")
    @ApiResponses({@ApiResponse(code = 200, message = "The mounts."),
                   @ApiResponse(code = 401, message = "Must be authenticated to access the XNAT REST API."),
                   @ApiResponse(code = 403, message = "Not authorized."),
                   @ApiResponse(code = 500, message = "Unexpected error")})
    @XapiRequestMapping(value = "/users/{username}/mounts", produces = APPLICATION_JSON_VALUE, method = PUT, restrictTo = AccessLevel.User)
    public List<Mount> putMounts(@ApiParam(value = "username", required = true) @PathVariable("username") @Username final String username) throws InsufficientPrivilegesException, BaseXnatExperimentdata.UnknownPrimaryProjectException, DBPoolException, SQLException, InvalidArchiveStructure, IOException {
        return jupyterHubUserOptionsService.putProjectMounts(callerNamed(username), "");
    }

    @ApiOperation(value = "Makes read-only data mounts of every project a user can read, for one of the user's named servers.",
                  notes = MOUNTS_NOTES, response = Mount.class, responseContainer = "List")
    @ApiResponses({@ApiResponse(code = 200, message = "The mounts."),
                   @ApiResponse(code = 400, message = "Invalid server name."),
                   @ApiResponse(code = 401, message = "Must be authenticated to access the XNAT REST API."),
                   @ApiResponse(code = 403, message = "Not authorized."),
                   @ApiResponse(code = 500, message = "Unexpected error")})
    @XapiRequestMapping(value = "/users/{username}/mounts/{servername}", produces = APPLICATION_JSON_VALUE, method = PUT, restrictTo = AccessLevel.User)
    public List<Mount> putNamedMounts(@ApiParam(value = "username", required = true) @PathVariable("username") @Username final String username,
                                      @ApiParam(value = "servername", required = true) @PathVariable("servername") final String servername) throws DataFormatException, InsufficientPrivilegesException, BaseXnatExperimentdata.UnknownPrimaryProjectException, DBPoolException, SQLException, InvalidArchiveStructure, IOException {
        validateServerName(servername);
        return jupyterHubUserOptionsService.putProjectMounts(callerNamed(username), servername);
    }

    @ApiOperation(value = "Removes the links made for the mounts of a user's default server.")
    @ApiResponses({@ApiResponse(code = 204, message = "Removed, or there was nothing to remove."),
                   @ApiResponse(code = 401, message = "Must be authenticated to access the XNAT REST API."),
                   @ApiResponse(code = 403, message = "Not authorized."),
                   @ApiResponse(code = 500, message = "Unexpected error")})
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @XapiRequestMapping(value = "/users/{username}/mounts", method = DELETE, restrictTo = AccessLevel.User)
    public void deleteMounts(@ApiParam(value = "username", required = true) @PathVariable("username") @Username final String username) throws InsufficientPrivilegesException, IOException {
        jupyterHubUserOptionsService.removeProjectMounts(callerNamed(username), "");
    }

    @ApiOperation(value = "Removes the links made for the mounts of one of a user's named servers.")
    @ApiResponses({@ApiResponse(code = 204, message = "Removed, or there was nothing to remove."),
                   @ApiResponse(code = 400, message = "Invalid server name."),
                   @ApiResponse(code = 401, message = "Must be authenticated to access the XNAT REST API."),
                   @ApiResponse(code = 403, message = "Not authorized."),
                   @ApiResponse(code = 500, message = "Unexpected error")})
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @XapiRequestMapping(value = "/users/{username}/mounts/{servername}", method = DELETE, restrictTo = AccessLevel.User)
    public void deleteNamedMounts(@ApiParam(value = "username", required = true) @PathVariable("username") @Username final String username,
                                  @ApiParam(value = "servername", required = true) @PathVariable("servername") final String servername) throws DataFormatException, InsufficientPrivilegesException, IOException {
        validateServerName(servername);
        jupyterHubUserOptionsService.removeProjectMounts(callerNamed(username), servername);
    }

    @ApiOperation(value = "Issues an XNAT alias token for the signed-in user.",
                  notes = "For a JupyterHub that starts servers itself, to give a server a token that ends with it. The token expires after "
                          + "expiresIn seconds, or at the site's alias token timeout if that is sooner.",
                  response = XnatToken.class)
    @ApiResponses({@ApiResponse(code = 200, message = "The token."),
                   @ApiResponse(code = 400, message = "expiresIn is not a positive number of seconds."),
                   @ApiResponse(code = 401, message = "Must be authenticated to access the XNAT REST API."),
                   @ApiResponse(code = 403, message = "Not authorized."),
                   @ApiResponse(code = 500, message = "Unexpected error")})
    @XapiRequestMapping(value = "/users/{username}/tokens/xnat", produces = APPLICATION_JSON_VALUE, method = POST, restrictTo = AccessLevel.User)
    public XnatToken createXnatToken(@ApiParam(value = "username", required = true) @PathVariable("username") @Username final String username,
                                     @ApiParam(value = "expiresIn", required = true) @RequestParam("expiresIn") final long expiresIn) throws DataFormatException, InsufficientPrivilegesException {
        if (expiresIn <= 0) {
            throw new DataFormatException("expiresIn must be a positive number of seconds.");
        }
        return jupyterHubUserOptionsService.issueXnatToken(callerNamed(username), expiresIn);
    }

    private UserI callerNamed(final String username) throws InsufficientPrivilegesException {
        final UserI user = getSessionUser();
        if (!StringUtils.equals(user.getUsername(), username)) {
            throw new InsufficientPrivilegesException(user.getUsername());
        }
        return user;
    }

    private static void validateServerName(final String servername) throws DataFormatException {
        if (!SERVER_NAME.matcher(servername).matches()) {
            throw new DataFormatException("Server name must be 1 to 64 letters, digits, dots, underscores and dashes, starting with a letter or digit.");
        }
    }

    @ApiOperation(value = "Event tracking for the Jupyter notebook server", hidden = true)
    @XapiRequestMapping(value = "/users/{username}/server/events", produces = APPLICATION_JSON_VALUE, method = GET, restrictTo = AccessLevel.Admin)
    public Map<String, String> getEvents(@ApiParam(value = "username", required = true) @PathVariable("username") @Username final String username) throws UserNotFoundException, UserInitException, NotFoundException, org.nrg.framework.exceptions.NotFoundException {
        UserI user = getUserManagementService().getUser(username);

        final String eventTrackingId = jupyterHubUserOptionsService.retrieveUserOptions(user, "").orElseThrow(() -> new NotFoundException("Cannot find event tracking ID")).getEventTrackingId();
        EventTrackingData eventTrackingData = eventTrackingDataHibernateService.findByKey(eventTrackingId, user.getID());

        Map<String, String> response = new HashMap<>();
        response.put("lastUpdated", eventTrackingData.getTimestamp().toString());
        response.put("eventTrackingId", eventTrackingId);
        response.put("payload", eventTrackingData.getPayload());
        response.put("succeeded", String.valueOf(eventTrackingData.getSucceeded()));
        response.put("finalMessage", eventTrackingData.getFinalMessage());

        return response;
    }

    @ApiOperation(value = "Stops a users Jupyter server", notes = "Use the Event Tracking API to track progress.")
    @ApiResponses({@ApiResponse(code = 200, message = "Jupyter server successfully stopped."),
                   @ApiResponse(code = 401, message = "Must be authenticated to access the XNAT REST API."),
                   @ApiResponse(code = 403, message = "Not authorized."),
                   @ApiResponse(code = 500, message = "Unexpected error")})
    @XapiRequestMapping(value = "/users/{username}/server", method = DELETE, restrictTo = AccessLevel.User)
    public void stopServer(@ApiParam(value = "username", required = true) @PathVariable("username") @Username final String username,
                           @ApiParam(value = "eventTrackingId", required = true) @RequestParam(value = "eventTrackingId") final String eventTrackingId) throws UserNotFoundException, UserInitException {
        UserI user = getUserManagementService().getUser(username);
        jupyterHubService.stopServer(user, eventTrackingId);
    }

    @ApiOperation(value = "Stops a users named Jupyter server",
                  notes = "Use the Event Tracking API to track progress.")
    @ApiResponses({@ApiResponse(code = 200, message = "Jupyter server successfully stopped."),
                   @ApiResponse(code = 401, message = "Must be authenticated to access the XNAT REST API."),
                   @ApiResponse(code = 403, message = "Not authorized."),
                   @ApiResponse(code = 500, message = "Unexpected error")})
    @XapiRequestMapping(value = "/users/{username}/server/{serverName}", method = DELETE, restrictTo = AccessLevel.User)
    public void stopServer(@ApiParam(value = "username", required = true) @PathVariable("username") @Username final String username,
                           @ApiParam(value = "serverName", required = true) @PathVariable("serverName") final String serverName,
                           @ApiParam(value = "eventTrackingId", required = true) @RequestParam(value = "eventTrackingId") final String eventTrackingId) throws UserNotFoundException, UserInitException {
        UserI user = getUserManagementService().getUser(username);
        jupyterHubService.stopServer(user, serverName, eventTrackingId);
    }

    @ApiOperation(value = "Create new API Token", notes = "Creates new access scoped API token for use with JupyterHub")
    @ApiResponses({@ApiResponse(code = 200, message = "Token created."),
                   @ApiResponse(code = 401, message = "Must be authenticated to access the XNAT REST API."),
                   @ApiResponse(code = 403, message = "Not authorized."),
                   @ApiResponse(code = 500, message = "Unexpected error")})
    @XapiRequestMapping(value = "/users/{username}/tokens", method = POST, restrictTo = AccessLevel.User)
    public Token createToken(@ApiParam(value = "username", required = true) @PathVariable("username") @Username final String username,
                             @ApiParam(value = "note", required = true) @RequestParam("note") final String note,
                             @ApiParam(value = "expiresIn", required = true) @RequestParam(value = "expiresIn") final Integer expiresIn) throws UserNotFoundException, UserInitException {
        UserI user = getUserManagementService().getUser(username);
        return jupyterHubService.createToken(user, note, expiresIn);
    }

    private UserI getUserI(final String username) throws UserNotFoundException, UserInitException {
        return getUserManagementService().getUser(username);
    }

    /**
     * Checks if the server start request is for starting a dashboard or a notebook.
     * @param serverStartRequest The server start request to check.
     * @return True if the server start request is for a dashboard, false otherwise.
     */
    protected boolean isNotDashboard(ServerStartRequest serverStartRequest) {
        return serverStartRequest.getDashboardConfigId() == null;
    }

    /**
     * Checks if the user is authorized to start a Jupyter notebook server (not a dashboard).
     * @param user The user to check.
     * @throws InsufficientPrivilegesException If the user is not authorized to start a Jupyter notebook server.
     */
    protected void checkJupyterAuthorization(UserI user) throws InsufficientPrivilegesException {
        final boolean allUsersCanStartJupyter = jupyterHubPreferences.getAllUsersCanStartJupyter();
        final boolean userHasJupyterRole = roleHolder.checkRole(user, RoleUtils.JUPYTER_ROLE_NAME);

        // If all users can't start jupyter and the user doesn't have the jupyter role, then they are not authorized
        if (!allUsersCanStartJupyter && !userHasJupyterRole) {
            throw new InsufficientPrivilegesException(user.getUsername());
        }
    }

}
