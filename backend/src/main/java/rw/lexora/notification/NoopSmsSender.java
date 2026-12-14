package rw.lexora.notification;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;

/** Used when no SMS provider is configured. Logs nothing about the number or the text. */
@Component
@ConditionalOnExpression("'${lexora.sms.api-key:}' == ''")
public class NoopSmsSender implements SmsSender {
    private static final Logger log = LoggerFactory.getLogger(NoopSmsSender.class);

    @Override
    public boolean send(String phone, String text) {
        log.debug("No SMS provider configured; text message was not sent");
        return false;
    }
}
