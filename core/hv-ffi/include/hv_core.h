/* HolyVideo core v1 C-ABI facade.
 * All strings returned by this library must be freed with hv_string_free().
 * Requests and responses are UTF-8 JSON strings with apiVersion = 1.
 */
#ifndef HOLYVIDEO_CORE_H
#define HOLYVIDEO_CORE_H

#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

uint32_t hv_api_version(void);
char *hv_version_json(void);
void hv_string_free(char *pointer);
char *hv_last_error(void);

uint64_t hv_session_create(const char *config_json);
int32_t hv_session_destroy(uint64_t handle);
char *hv_session_info(uint64_t handle);
char *hv_session_call(uint64_t handle, const char *method, const char *payload_json);

uint64_t hv_task_submit(uint64_t handle, const char *method, const char *payload_json);
char *hv_task_poll(uint64_t task_handle);
int32_t hv_task_cancel(uint64_t task_handle);

#ifdef __cplusplus
}
#endif

#endif /* HOLYVIDEO_CORE_H */
