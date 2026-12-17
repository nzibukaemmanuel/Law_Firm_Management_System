package rw.lexora.system;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;
import rw.lexora.support.ApiTestBase;
import rw.lexora.system.SystemStatusService.State;

/** System status warns when no backup is recorded or the last one is old. */
@TestPropertySource(properties = "lexora.backup.monitor=true")
class BackupStatusIntegrationTest extends ApiTestBase {
    @Autowired SystemStatusService status;

    @Test
    void warnsWhenThereIsNoBackupThenWhenItIsOldThenGoesQuietWhenFresh() {
        jdbc.update("delete from backup_log");
        assertThat(status.backup().state()).isEqualTo(State.WARN);

        jdbc.update("insert into backup_log (taken_at) values (now() - interval '40 hours')");
        assertThat(status.backup().state()).isEqualTo(State.WARN);
        jdbc.update("insert into backup_log (taken_at) values (now() - interval '100 hours')");
        assertThat(status.backup().state()).isEqualTo(State.WARN); // the newest one still counts

        jdbc.update("delete from backup_log");
        jdbc.update("insert into backup_log (taken_at) values (now() - interval '80 hours')");
        assertThat(status.backup().state()).isEqualTo(State.DOWN);

        jdbc.update("insert into backup_log (db_bytes) values (1000)");
        assertThat(status.backup().state()).isEqualTo(State.OK);
        jdbc.update("delete from backup_log");
    }
}
