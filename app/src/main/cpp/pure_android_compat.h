#ifndef BRAT_PURE_ANDROID_COMPAT_H
#define BRAT_PURE_ANDROID_COMPAT_H
#include <errno.h>
#include <stddef.h>
#include <stdlib.h>

/* Android API 26 does not expose C11 aligned_alloc in its public libc headers.
 * Pure uses 64-byte alignment; posix_memalign is available at our minSdk. */
static inline void *brat_aligned_alloc(size_t alignment, size_t size) {
    if (alignment == 0 || (alignment & (alignment - 1)) != 0 || size % alignment != 0) {
        errno = EINVAL;
        return NULL;
    }
    void *ptr = NULL;
    int rc = posix_memalign(&ptr, alignment, size);
    if (rc != 0) {
        errno = rc;
        return NULL;
    }
    return ptr;
}
#define aligned_alloc brat_aligned_alloc
#endif
