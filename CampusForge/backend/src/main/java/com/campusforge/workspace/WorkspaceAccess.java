package com.campusforge.workspace;

import com.campusforge.api.ApiException;
import com.campusforge.memberships.MembershipService;
import com.campusforge.projects.ProjectAccess;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class WorkspaceAccess {
    private final MembershipService memberships;
    private final ProjectAccess projects;

    WorkspaceAccess(MembershipService memberships, ProjectAccess projects) {
        this.memberships = memberships;
        this.projects = projects;
    }

    public void requireMember(UUID projectId, UUID viewer) {
        if (!memberships.contains(projectId, viewer)) {
            throw new ApiException(404, "WORKSPACE_NOT_FOUND", "Workspace could not be found.");
        }
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void lockForWrite(UUID projectId, UUID viewer) {
        requireMember(projectId, viewer);
        var project = projects.lock(projectId);
        requireMember(projectId, viewer);
        if ("ARCHIVED".equals(project.status())) {
            throw new ApiException(409, "WORKSPACE_READ_ONLY", "The archived workspace is read-only.");
        }
    }
}
