package kniet.capypad.notification;

import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Tells a person which of their notes their partner changed since they last opened them. A change is anything done to
 * an item: adding, editing (content or category), ticking or deleting one. Renaming the note or switching its sharing
 * is not.
 */
@Service
public class ChangeNotificationService {

    private final ChangeNotificationRepository changeNotificationRepository;

    ChangeNotificationService(ChangeNotificationRepository changeNotificationRepository) {
        this.changeNotificationRepository = changeNotificationRepository;
    }

    /**
     * Ids of the person's notes that another person changed an item of since the person last visited the note. The
     * person's own changes never count. A note the person has never visited counts as soon as another person changed
     * an item of it. A change counts only when it happened strictly after the visit: one at the very instant of the
     * visit was seen. Notes the person may not reach are never reported.
     */
    @Transactional(readOnly = true)
    public Set<Long> changedNoteIdsFor(long userId) {
        return changeNotificationRepository.findChangedNoteIds(userId);
    }
}
