#include <jni.h>
#include <vulkan/vulkan.h>

#include <sstream>
#include <chrono>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <limits>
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
             << "{\"name\":\"" << escapeJson(properties.deviceName) << "\""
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


extern "C" JNIEXPORT jlongArray JNICALL
Java_com_bratai_assistant_graphics_benchmark_VulkanNativeProbe_nativeRunCompute(
    JNIEnv* env,
    jobject /* receiver */,
    jbyteArray shaderBytes,
    jint valueCount,
    jint warmupIterations,
    jint samplesPerRepetition,
    jint repetitions
) {
    auto throwError = [&](const std::string& message) {
        jclass exceptionClass = env->FindClass("java/lang/IllegalStateException");
        if (exceptionClass != nullptr) env->ThrowNew(exceptionClass, message.c_str());
    };

    if (shaderBytes == nullptr || valueCount <= 0 || warmupIterations < 0 ||
        samplesPerRepetition <= 0 || repetitions <= 0) {
        throwError("Invalid Vulkan compute benchmark arguments");
        return nullptr;
    }

    const jsize shaderLength = env->GetArrayLength(shaderBytes);
    if (shaderLength <= 0 || (shaderLength % 4) != 0) {
        throwError("SPIR-V shader byte length must be non-zero and divisible by four");
        return nullptr;
    }
    std::vector<uint32_t> shaderCode(static_cast<size_t>(shaderLength) / 4);
    env->GetByteArrayRegion(
        shaderBytes, 0, shaderLength,
        reinterpret_cast<jbyte*>(shaderCode.data())
    );
    if (env->ExceptionCheck()) return nullptr;
    if (shaderCode.empty() || shaderCode[0] != 0x07230203u) {
        throwError("The supplied shader is not a valid SPIR-V module");
        return nullptr;
    }

    VkInstance instance = VK_NULL_HANDLE;
    VkDevice device = VK_NULL_HANDLE;
    VkBuffer buffer = VK_NULL_HANDLE;
    VkDeviceMemory memory = VK_NULL_HANDLE;
    VkDescriptorSetLayout descriptorLayout = VK_NULL_HANDLE;
    VkPipelineLayout pipelineLayout = VK_NULL_HANDLE;
    VkShaderModule shaderModule = VK_NULL_HANDLE;
    VkPipeline pipeline = VK_NULL_HANDLE;
    VkDescriptorPool descriptorPool = VK_NULL_HANDLE;
    VkCommandPool commandPool = VK_NULL_HANDLE;
    VkCommandBuffer commandBuffer = VK_NULL_HANDLE;
    VkFence fence = VK_NULL_HANDLE;
    void* mappedMemory = nullptr;
    std::string error;
    std::vector<jlong> samples;
    samples.reserve(static_cast<size_t>(samplesPerRepetition) * static_cast<size_t>(repetitions));
    uint32_t validationBits = 0;

    auto checkVk = [&](VkResult result, const char* stage) -> bool {
        if (result == VK_SUCCESS) return true;
        std::ostringstream stream;
        stream << stage << " failed with VkResult " << static_cast<int>(result);
        error = stream.str();
        return false;
    };

    do {
        VkApplicationInfo appInfo{};
        appInfo.sType = VK_STRUCTURE_TYPE_APPLICATION_INFO;
        appInfo.pApplicationName = "BRAT Rendering Benchmark";
        appInfo.applicationVersion = 1;
        appInfo.pEngineName = "BRAT Benchmark";
        appInfo.engineVersion = 1;
        appInfo.apiVersion = VK_API_VERSION_1_0;

        VkInstanceCreateInfo instanceInfo{};
        instanceInfo.sType = VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO;
        instanceInfo.pApplicationInfo = &appInfo;
        if (!checkVk(vkCreateInstance(&instanceInfo, nullptr, &instance), "vkCreateInstance")) break;

        uint32_t physicalCount = 0;
        if (!checkVk(vkEnumeratePhysicalDevices(instance, &physicalCount, nullptr),
                     "vkEnumeratePhysicalDevices(count)")) break;
        if (physicalCount == 0) {
            error = "Vulkan exposed no physical devices";
            break;
        }
        std::vector<VkPhysicalDevice> physicalDevices(physicalCount);
        if (!checkVk(vkEnumeratePhysicalDevices(instance, &physicalCount, physicalDevices.data()),
                     "vkEnumeratePhysicalDevices(list)")) break;

        VkPhysicalDevice physicalDevice = VK_NULL_HANDLE;
        uint32_t queueFamilyIndex = std::numeric_limits<uint32_t>::max();
        VkPhysicalDeviceProperties properties{};
        for (const VkPhysicalDevice candidate : physicalDevices) {
            VkPhysicalDeviceProperties candidateProperties{};
            vkGetPhysicalDeviceProperties(candidate, &candidateProperties);
            if (static_cast<VkDeviceSize>(valueCount) * sizeof(float) >
                candidateProperties.limits.maxStorageBufferRange) continue;
            uint32_t familyCount = 0;
            vkGetPhysicalDeviceQueueFamilyProperties(candidate, &familyCount, nullptr);
            std::vector<VkQueueFamilyProperties> families(familyCount);
            vkGetPhysicalDeviceQueueFamilyProperties(candidate, &familyCount, families.data());
            for (uint32_t family = 0; family < familyCount; ++family) {
                if (families[family].queueCount > 0 &&
                    (families[family].queueFlags & VK_QUEUE_COMPUTE_BIT) != 0 &&
                    candidateProperties.limits.maxComputeWorkGroupCount[0] >=
                        static_cast<uint32_t>((valueCount + 63) / 64)) {
                    physicalDevice = candidate;
                    queueFamilyIndex = family;
                    properties = candidateProperties;
                    break;
                }
            }
            if (physicalDevice != VK_NULL_HANDLE) break;
        }
        if (physicalDevice == VK_NULL_HANDLE) {
            error = "No Vulkan physical device exposes a suitable compute queue and storage-buffer range";
            break;
        }

        const float queuePriority = 1.0f;
        VkDeviceQueueCreateInfo queueInfo{};
        queueInfo.sType = VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO;
        queueInfo.queueFamilyIndex = queueFamilyIndex;
        queueInfo.queueCount = 1;
        queueInfo.pQueuePriorities = &queuePriority;

        VkDeviceCreateInfo deviceInfo{};
        deviceInfo.sType = VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO;
        deviceInfo.queueCreateInfoCount = 1;
        deviceInfo.pQueueCreateInfos = &queueInfo;
        if (!checkVk(vkCreateDevice(physicalDevice, &deviceInfo, nullptr, &device),
                     "vkCreateDevice")) break;
        VkQueue queue = VK_NULL_HANDLE;
        vkGetDeviceQueue(device, queueFamilyIndex, 0, &queue);
        if (queue == VK_NULL_HANDLE) {
            error = "vkGetDeviceQueue returned a null compute queue";
            break;
        }

        const VkDeviceSize bufferSize = static_cast<VkDeviceSize>(valueCount) * sizeof(float);
        VkBufferCreateInfo bufferInfo{};
        bufferInfo.sType = VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO;
        bufferInfo.size = bufferSize;
        bufferInfo.usage = VK_BUFFER_USAGE_STORAGE_BUFFER_BIT;
        bufferInfo.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
        if (!checkVk(vkCreateBuffer(device, &bufferInfo, nullptr, &buffer), "vkCreateBuffer")) break;

        VkMemoryRequirements memoryRequirements{};
        vkGetBufferMemoryRequirements(device, buffer, &memoryRequirements);
        VkPhysicalDeviceMemoryProperties memoryProperties{};
        vkGetPhysicalDeviceMemoryProperties(physicalDevice, &memoryProperties);
        uint32_t memoryTypeIndex = std::numeric_limits<uint32_t>::max();
        for (uint32_t index = 0; index < memoryProperties.memoryTypeCount; ++index) {
            const VkMemoryPropertyFlags flags = memoryProperties.memoryTypes[index].propertyFlags;
            if ((memoryRequirements.memoryTypeBits & (1u << index)) != 0 &&
                (flags & (VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT |
                          VK_MEMORY_PROPERTY_HOST_COHERENT_BIT)) ==
                    (VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT |
                     VK_MEMORY_PROPERTY_HOST_COHERENT_BIT)) {
                memoryTypeIndex = index;
                break;
            }
        }
        if (memoryTypeIndex == std::numeric_limits<uint32_t>::max()) {
            error = "No host-visible coherent Vulkan memory type for benchmark buffer";
            break;
        }

        VkMemoryAllocateInfo allocationInfo{};
        allocationInfo.sType = VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO;
        allocationInfo.allocationSize = memoryRequirements.size;
        allocationInfo.memoryTypeIndex = memoryTypeIndex;
        if (!checkVk(vkAllocateMemory(device, &allocationInfo, nullptr, &memory),
                     "vkAllocateMemory")) break;
        if (!checkVk(vkBindBufferMemory(device, buffer, memory, 0), "vkBindBufferMemory")) break;
        if (!checkVk(vkMapMemory(device, memory, 0, bufferSize, 0, &mappedMemory), "vkMapMemory")) break;

        auto* values = static_cast<float*>(mappedMemory);
        for (jint index = 0; index < valueCount; ++index) {
            values[index] = static_cast<float>(index % 97) / 97.0f;
        }

        VkDescriptorSetLayoutBinding binding{};
        binding.binding = 0;
        binding.descriptorType = VK_DESCRIPTOR_TYPE_STORAGE_BUFFER;
        binding.descriptorCount = 1;
        binding.stageFlags = VK_SHADER_STAGE_COMPUTE_BIT;
        VkDescriptorSetLayoutCreateInfo descriptorLayoutInfo{};
        descriptorLayoutInfo.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO;
        descriptorLayoutInfo.bindingCount = 1;
        descriptorLayoutInfo.pBindings = &binding;
        if (!checkVk(vkCreateDescriptorSetLayout(
                device, &descriptorLayoutInfo, nullptr, &descriptorLayout),
                "vkCreateDescriptorSetLayout")) break;

        VkPushConstantRange pushRange{};
        pushRange.stageFlags = VK_SHADER_STAGE_COMPUTE_BIT;
        pushRange.offset = 0;
        pushRange.size = 8;
        VkPipelineLayoutCreateInfo pipelineLayoutInfo{};
        pipelineLayoutInfo.sType = VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO;
        pipelineLayoutInfo.setLayoutCount = 1;
        pipelineLayoutInfo.pSetLayouts = &descriptorLayout;
        pipelineLayoutInfo.pushConstantRangeCount = 1;
        pipelineLayoutInfo.pPushConstantRanges = &pushRange;
        if (!checkVk(vkCreatePipelineLayout(
                device, &pipelineLayoutInfo, nullptr, &pipelineLayout),
                "vkCreatePipelineLayout")) break;

        VkShaderModuleCreateInfo shaderInfo{};
        shaderInfo.sType = VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO;
        shaderInfo.codeSize = shaderCode.size() * sizeof(uint32_t);
        shaderInfo.pCode = shaderCode.data();
        if (!checkVk(vkCreateShaderModule(device, &shaderInfo, nullptr, &shaderModule),
                     "vkCreateShaderModule")) break;

        VkPipelineShaderStageCreateInfo stageInfo{};
        stageInfo.sType = VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO;
        stageInfo.stage = VK_SHADER_STAGE_COMPUTE_BIT;
        stageInfo.module = shaderModule;
        stageInfo.pName = "main";
        VkComputePipelineCreateInfo pipelineInfo{};
        pipelineInfo.sType = VK_STRUCTURE_TYPE_COMPUTE_PIPELINE_CREATE_INFO;
        pipelineInfo.stage = stageInfo;
        pipelineInfo.layout = pipelineLayout;
        if (!checkVk(vkCreateComputePipelines(
                device, VK_NULL_HANDLE, 1, &pipelineInfo, nullptr, &pipeline),
                "vkCreateComputePipelines")) break;

        VkDescriptorPoolSize poolSize{};
        poolSize.type = VK_DESCRIPTOR_TYPE_STORAGE_BUFFER;
        poolSize.descriptorCount = 1;
        VkDescriptorPoolCreateInfo poolInfo{};
        poolInfo.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO;
        poolInfo.maxSets = 1;
        poolInfo.poolSizeCount = 1;
        poolInfo.pPoolSizes = &poolSize;
        if (!checkVk(vkCreateDescriptorPool(device, &poolInfo, nullptr, &descriptorPool),
                     "vkCreateDescriptorPool")) break;

        VkDescriptorSetAllocateInfo setAllocateInfo{};
        setAllocateInfo.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO;
        setAllocateInfo.descriptorPool = descriptorPool;
        setAllocateInfo.descriptorSetCount = 1;
        setAllocateInfo.pSetLayouts = &descriptorLayout;
        VkDescriptorSet descriptorSet = VK_NULL_HANDLE;
        if (!checkVk(vkAllocateDescriptorSets(device, &setAllocateInfo, &descriptorSet),
                     "vkAllocateDescriptorSets")) break;

        VkDescriptorBufferInfo descriptorBufferInfo{};
        descriptorBufferInfo.buffer = buffer;
        descriptorBufferInfo.offset = 0;
        descriptorBufferInfo.range = bufferSize;
        VkWriteDescriptorSet writeDescriptor{};
        writeDescriptor.sType = VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
        writeDescriptor.dstSet = descriptorSet;
        writeDescriptor.dstBinding = 0;
        writeDescriptor.descriptorCount = 1;
        writeDescriptor.descriptorType = VK_DESCRIPTOR_TYPE_STORAGE_BUFFER;
        writeDescriptor.pBufferInfo = &descriptorBufferInfo;
        vkUpdateDescriptorSets(device, 1, &writeDescriptor, 0, nullptr);

        VkCommandPoolCreateInfo commandPoolInfo{};
        commandPoolInfo.sType = VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO;
        commandPoolInfo.flags = VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT;
        commandPoolInfo.queueFamilyIndex = queueFamilyIndex;
        if (!checkVk(vkCreateCommandPool(device, &commandPoolInfo, nullptr, &commandPool),
                     "vkCreateCommandPool")) break;

        VkCommandBufferAllocateInfo commandAllocateInfo{};
        commandAllocateInfo.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO;
        commandAllocateInfo.commandPool = commandPool;
        commandAllocateInfo.level = VK_COMMAND_BUFFER_LEVEL_PRIMARY;
        commandAllocateInfo.commandBufferCount = 1;
        if (!checkVk(vkAllocateCommandBuffers(device, &commandAllocateInfo, &commandBuffer),
                     "vkAllocateCommandBuffers")) break;

        VkFenceCreateInfo fenceInfo{};
        fenceInfo.sType = VK_STRUCTURE_TYPE_FENCE_CREATE_INFO;
        if (!checkVk(vkCreateFence(device, &fenceInfo, nullptr, &fence), "vkCreateFence")) break;

        struct PushParameters { uint32_t count; float phase; };
        uint64_t iteration = 0;
        auto executeDispatch = [&](bool captureTime) -> bool {
            if (!checkVk(vkResetCommandBuffer(commandBuffer, 0), "vkResetCommandBuffer")) return false;
            VkCommandBufferBeginInfo beginInfo{};
            beginInfo.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO;
            beginInfo.flags = VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT;
            if (!checkVk(vkBeginCommandBuffer(commandBuffer, &beginInfo), "vkBeginCommandBuffer")) return false;

            vkCmdBindPipeline(commandBuffer, VK_PIPELINE_BIND_POINT_COMPUTE, pipeline);
            vkCmdBindDescriptorSets(commandBuffer, VK_PIPELINE_BIND_POINT_COMPUTE,
                pipelineLayout, 0, 1, &descriptorSet, 0, nullptr);
            const PushParameters parameters{
                static_cast<uint32_t>(valueCount),
                static_cast<float>(iteration % 1000u) * 0.0001f
            };
            vkCmdPushConstants(commandBuffer, pipelineLayout, VK_SHADER_STAGE_COMPUTE_BIT,
                0, sizeof(PushParameters), &parameters);
            vkCmdDispatch(commandBuffer, static_cast<uint32_t>((valueCount + 63) / 64), 1, 1);

            VkBufferMemoryBarrier barrier{};
            barrier.sType = VK_STRUCTURE_TYPE_BUFFER_MEMORY_BARRIER;
            barrier.srcAccessMask = VK_ACCESS_SHADER_WRITE_BIT;
            barrier.dstAccessMask = VK_ACCESS_SHADER_READ_BIT | VK_ACCESS_HOST_READ_BIT;
            barrier.srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
            barrier.dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
            barrier.buffer = buffer;
            barrier.offset = 0;
            barrier.size = bufferSize;
            vkCmdPipelineBarrier(commandBuffer,
                VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,
                VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT | VK_PIPELINE_STAGE_HOST_BIT,
                0, 0, nullptr, 1, &barrier, 0, nullptr);
            if (!checkVk(vkEndCommandBuffer(commandBuffer), "vkEndCommandBuffer")) return false;
            if (!checkVk(vkResetFences(device, 1, &fence), "vkResetFences")) return false;

            VkSubmitInfo submitInfo{};
            submitInfo.sType = VK_STRUCTURE_TYPE_SUBMIT_INFO;
            submitInfo.commandBufferCount = 1;
            submitInfo.pCommandBuffers = &commandBuffer;
            const auto start = std::chrono::steady_clock::now();
            if (!checkVk(vkQueueSubmit(queue, 1, &submitInfo, fence), "vkQueueSubmit")) return false;
            if (!checkVk(vkWaitForFences(device, 1, &fence, VK_TRUE, UINT64_MAX),
                         "vkWaitForFences")) return false;
            const auto end = std::chrono::steady_clock::now();
            if (captureTime) {
                samples.push_back(static_cast<jlong>(
                    std::chrono::duration_cast<std::chrono::nanoseconds>(end - start).count()
                ));
            }
            ++iteration;
            return true;
        };

        for (jint warmup = 0; warmup < warmupIterations; ++warmup) {
            if (!executeDispatch(false)) break;
        }
        if (!error.empty()) break;
        for (jint repetition = 0; repetition < repetitions && error.empty(); ++repetition) {
            for (jint sample = 0; sample < samplesPerRepetition; ++sample) {
                if (!executeDispatch(true)) break;
            }
        }
        if (!error.empty()) break;

        if (!std::isfinite(values[0]) || !std::isfinite(values[valueCount - 1])) {
            error = "Vulkan compute output validation found a non-finite value";
            break;
        }
        std::memcpy(&validationBits, &values[0], sizeof(validationBits));
    } while (false);

    if (device != VK_NULL_HANDLE) {
        vkDeviceWaitIdle(device);
        if (fence != VK_NULL_HANDLE) vkDestroyFence(device, fence, nullptr);
        if (commandPool != VK_NULL_HANDLE) vkDestroyCommandPool(device, commandPool, nullptr);
        if (pipeline != VK_NULL_HANDLE) vkDestroyPipeline(device, pipeline, nullptr);
        if (shaderModule != VK_NULL_HANDLE) vkDestroyShaderModule(device, shaderModule, nullptr);
        if (pipelineLayout != VK_NULL_HANDLE) vkDestroyPipelineLayout(device, pipelineLayout, nullptr);
        if (descriptorPool != VK_NULL_HANDLE) vkDestroyDescriptorPool(device, descriptorPool, nullptr);
        if (descriptorLayout != VK_NULL_HANDLE) vkDestroyDescriptorSetLayout(device, descriptorLayout, nullptr);
        if (buffer != VK_NULL_HANDLE) vkDestroyBuffer(device, buffer, nullptr);
        if (mappedMemory != nullptr && memory != VK_NULL_HANDLE) vkUnmapMemory(device, memory);
        if (memory != VK_NULL_HANDLE) vkFreeMemory(device, memory, nullptr);
        vkDestroyDevice(device, nullptr);
    }
    if (instance != VK_NULL_HANDLE) vkDestroyInstance(instance, nullptr);

    if (!error.empty()) {
        throwError(error);
        return nullptr;
    }

    std::vector<jlong> output;
    output.reserve(samples.size() + 1);
    output.push_back(static_cast<jlong>(validationBits));
    output.insert(output.end(), samples.begin(), samples.end());
    jlongArray result = env->NewLongArray(static_cast<jsize>(output.size()));
    if (result == nullptr) return nullptr;
    env->SetLongArrayRegion(result, 0, static_cast<jsize>(output.size()), output.data());
    return result;
}
