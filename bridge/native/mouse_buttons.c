#include <errno.h>
#include <jni.h>
#include <linux/input.h>
#include <sys/ioctl.h>
#include <string.h>

/* The descriptor is an existing, verified mouse lease. No opening, grabbing,
 * writing, input injection, or collection of other key states. */
JNIEXPORT jint JNICALL
Java_io_github_lengsukq_opaldesk_daemon_input_NativeMouseButtons_readMask(
        JNIEnv *env, jclass type, jint fd) {
    (void)env;
    (void)type;
    unsigned char keys[(KEY_MAX + 8) / 8];
    int result;
    do {
        memset(keys, 0, sizeof(keys));
        result = ioctl(fd, EVIOCGKEY(sizeof(keys)), keys);
    } while (result < 0 && errno == EINTR);
    if (result <= BTN_TASK / 8) return -1;
    int mask = 0;
    for (int button = BTN_LEFT; button <= BTN_TASK; ++button) {
        if (keys[button / 8] & (1u << (button % 8)))
            mask |= 1u << (button - BTN_LEFT);
    }
    return mask;
}
