#include <jni.h>
#include <vulkan/vulkan.h>

#include <sstream>
#include <string>
#include <vector>

static std::string escapeJson(const char* value) {
    std::string out;
    for (const unsigned char ch : std::string(value ? value : "")) {
        if (ch == '"' || ch == '\\') {
            out.push_back('\\');
            out.push_back(static_cast<char>(ch));
        } else if (ch >= 0x20) {
            out.push_back(static_cast<char>(ch));
        }
    }
    return out;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_bratai_assistant_graphics_benchmark_VulkanNativeProbe_nativeInspect(
    JNIEnv* env,
    jobject /* receiver */
) {
    VkApplicationInfo appInfo{};
    appInfo.sType = VK_STRUCTURE_TYPE_APPLICATION_INFO;
    appInfo.pApplicationName = "BRAT Rendering Benchmark";
    appInfo.applicationVersion = 1;
    appInfo.pEngineName = "BRAT Benchmark";
    appInfo.engineVersion = 1;
    appInfo.apiVersion = VK_API_VERSION_1_0;

    VkInstanceCreateInfo createInfo{};
    createInfo.sType = VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO;
    createInfo.pApplicationInfo = &appInfo;

    VkInstance instance = VK_NULL_HANDLE;
    const VkResult createResult = vkCreateInstance(&createInfo, nullptr, &instance);
    if (createResult != VK_SUCCESS) {
        std::ostringstream error;
        error << "{\"available\":false,\"stage\":\"vkCreateInstance\",\"vkResult\":"
              << static_cast<int>(createResult) << "}";
        return env->NewStringUTF(error.str().c_str());
    }

    uint32_t deviceCount = 0;
    VkResult result = vkEnumeratePhysicalDevices(instance, &deviceCount, nullptr);
    if (result != VK_SUCCESS || deviceCount == 0) {
        vkDestroyInstance(instance, nullptr);
        return env->NewStringUTF("{\"available\":false,\"stage\":\"enumeratePhysicalDevices\",\"deviceCount\":0}");
    }

    std::vector<VkPhysicalDevice> devices(deviceCount);
    result = vkEnumeratePhysicalDevices(instance, &deviceCount, devices.data());
    if (result != VK_SUCCESS) {
        vkDestroyInstance(instance, nullptr);
        return env->NewStringUTF("{\"available\":false,\"stage\":\"enumeratePhysicalDevices\",\"error\":\"enumeration failed\"}");
    }

    std::ostringstream json;
    json << "{\"available\":true,\"physicalDeviceCount\":" << deviceCount << ",\"devices\":[";
    for (uint32_t deviceIndex = 0; deviceIndex < deviceCount; ++deviceIndex) {
        const VkPhysicalDevice device = devices[deviceIndex];
        VkPhysicalDeviceProperties properties{};
        VkPhysicalDeviceFeatures features{};
        vkGetPhysicalDeviceProperties(device, &properties);
        vkGetPhysicalDeviceFeatures(device, &features);

        uint32_t queueCount = 0;
        vkGetPhysicalDeviceQueueFamilyProperties(device, &queueCount, nullptr);
        std::vector<VkQueueFamilyProperties> queues(queueCount);
        vkGetPhysicalDeviceQueueFamilyProperties(device, &queueCount, queues.data());

        bool computeQueue = false;
        bool graphicsQueue = false;
        json << (deviceIndex == 0 ? "" : ",")
             << "{\"name\":\"" << escapeJson(properties.deviceName.c_str()) << "\""
             << ",\"vendorId\":" << properties.vendorID
             << ",\"deviceId\":" << properties.deviceID
             << ",\"apiVersion\":\"" << VK_VERSION_MAJOR(properties.apiVersion)
             << "." << VK_VERSION_MINOR(properties.apiVersion)
             << "." << VK_VERSION_PATCH(properties.apiVersion) << "\""
             << ",\"driverVersion\":" << properties.driverVersion
             << ",\"maxComputeWorkGroupInvocations\":" << properties.limits.maxComputeWorkGroupInvocations
             << ",\"maxComputeWorkGroupSize\":["
             << properties.limits.maxComputeWorkGroupSize[0] << ","
             << properties.limits.maxComputeWorkGroupSize[1] << ","
             << properties.limits.maxComputeWorkGroupSize[2] << "]"
             << ",\"maxStorageBufferRange\":" << properties.limits.maxStorageBufferRange
             << ",\"maxComputeSharedMemorySize\":" << properties.limits.maxComputeSharedMemorySize
             << ",\"shaderFloat64\":" << (features.shaderFloat64 ? "true" : "false")
             << ",\"shaderInt64\":" << (features.shaderInt64 ? "true" : "false")
             << ",\"queueFamilies\":[";
        for (uint32_t queueIndex = 0; queueIndex < queueCount; ++queueIndex) {
            const auto flags = queues[queueIndex].queueFlags;
            const bool compute = (flags & VK_QUEUE_COMPUTE_BIT) != 0;
            const bool graphics = (flags & VK_QUEUE_GRAPHICS_BIT) != 0;
            computeQueue = computeQueue || compute;
            graphicsQueue = graphicsQueue || graphics;
            json << (queueIndex == 0 ? "" : ",")
                 << "{\"index\":" << queueIndex
                 << ",\"queueCount\":" << queues[queueIndex].queueCount
                 << ",\"compute\":" << (compute ? "true" : "false")
                 << ",\"graphics\":" << (graphics ? "true" : "false")
                 << ",\"transfer\":" << ((flags & VK_QUEUE_TRANSFER_BIT) ? "true" : "false")
                 << "}";
        }
        json << "],\"hasComputeQueue\":" << (computeQueue ? "true" : "false")
             << ",\"hasGraphicsQueue\":" << (graphicsQueue ? "true" : "false")
             << "}";
    }
    json << "]}";
    vkDestroyInstance(instance, nullptr);
    return env->NewStringUTF(json.str().c_str());
}
