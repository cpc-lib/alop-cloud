package cc.ivera.alop.iam.domain.repository;

import cc.ivera.alop.iam.domain.model.UserId;
import cc.ivera.alop.iam.domain.role.PlatformRole;
import cc.ivera.alop.iam.domain.user.PlatformUser;
import java.util.List;
import java.util.Optional;

/** Pure domain repository port for platform operators and their platform roles. */
public interface PlatformIdentityRepository {
  Optional<PlatformUser> findPlatformUser(UserId userId);

  List<PlatformRole> findActivePlatformRoles(UserId userId);
}
