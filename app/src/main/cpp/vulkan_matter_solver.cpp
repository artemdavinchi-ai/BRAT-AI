#include <jni.h>
#include <vulkan/vulkan.h>

#include <algorithm>
#include <cstdint>
#include <cstring>
#include <limits>
#include <stdexcept>
#include <string>
#include <vector>

namespace {
void vkCheck(VkResult result, const char* operation) {
    if (result != VK_SUCCESS) {
        throw std::runtime_error(std::string(operation) + " failed: " +
                                 std::to_string(static_cast<int>(result)));
    }
}

template <typename T>
std::vector<T> readArray(JNIEnv* env, jarray array, const char* label);

template <>
std::vector<float> readArray<float>(JNIEnv* env, jarray array, const char* label) {
    if (!array) throw std::runtime_error(std::string(label) + " is null");
    const jsize count = env->GetArrayLength(array);
    std::vector<float> result(static_cast<size_t>(count));
    if (count) env->GetFloatArrayRegion(static_cast<jfloatArray>(array), 0, count, result.data());
    if (env->ExceptionCheck()) throw std::runtime_error(std::string("Could not read ") + label);
    return result;
}

template <>
std::vector<int32_t> readArray<int32_t>(JNIEnv* env, jarray array, const char* label) {
    if (!array) throw std::runtime_error(std::string(label) + " is null");
    const jsize count = env->GetArrayLength(array);
    std::vector<int32_t> result(static_cast<size_t>(count));
    if (count) env->GetIntArrayRegion(static_cast<jintArray>(array), 0, count, result.data());
    if (env->ExceptionCheck()) throw std::runtime_error(std::string("Could not read ") + label);
    return result;
}

std::vector<uint32_t> readShader(JNIEnv* env, jbyteArray array, const char* label) {
    if (!array) throw std::runtime_error(std::string(label) + " shader is null");
    const jsize length = env->GetArrayLength(array);
    if (length <= 0 || (length % 4) != 0) {
        throw std::runtime_error(std::string(label) + " shader has invalid SPIR-V size");
    }
    std::vector<uint32_t> code(static_cast<size_t>(length) / 4);
    env->GetByteArrayRegion(array, 0, length, reinterpret_cast<jbyte*>(code.data()));
    if (env->ExceptionCheck() || code.empty() || code[0] != 0x07230203u) {
        throw std::runtime_error(std::string(label) + " shader is not valid SPIR-V");
    }
    return code;
}

struct Buffer {
    VkBuffer handle = VK_NULL_HANDLE;
    VkDeviceMemory memory = VK_NULL_HANDLE;
    void* mapped = nullptr;
    VkDeviceSize size = 0;
};

struct MatterVk {
    VkInstance instance = VK_NULL_HANDLE;
    VkPhysicalDevice physical = VK_NULL_HANDLE;
    VkDevice device = VK_NULL_HANDLE;
    VkQueue queue = VK_NULL_HANDLE;
    uint32_t queueFamily = 0;
    VkDescriptorSetLayout descriptorLayout = VK_NULL_HANDLE;
    VkPipelineLayout pipelineLayout = VK_NULL_HANDLE;
    VkDescriptorPool descriptorPool = VK_NULL_HANDLE;
    VkPipeline volumePipeline = VK_NULL_HANDLE;
    VkPipeline forcePipeline = VK_NULL_HANDLE;
    VkPipeline integratePipeline = VK_NULL_HANDLE;
    VkCommandPool commandPool = VK_NULL_HANDLE;
    VkCommandBuffer commandBuffer = VK_NULL_HANDLE;
    VkFence fence = VK_NULL_HANDLE;
    std::vector<Buffer> buffers;

    uint32_t memoryType(uint32_t bits) {
        VkPhysicalDeviceMemoryProperties props{};
        vkGetPhysicalDeviceMemoryProperties(physical, &props);
        for (uint32_t i = 0; i < props.memoryTypeCount; ++i) {
            const auto flags = props.memoryTypes[i].propertyFlags;
            if ((bits & (1u << i)) &&
                (flags & (VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT)) ==
                    (VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT)) return i;
        }
        throw std::runtime_error("No host-visible coherent Vulkan memory type");
    }

    Buffer makeBuffer(const void* source, size_t byteCount) {
        Buffer b{};
        b.size = std::max<VkDeviceSize>(static_cast<VkDeviceSize>(byteCount), 4);
        VkBufferCreateInfo info{};
        info.sType = VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO;
        info.size = b.size;
        info.usage = VK_BUFFER_USAGE_STORAGE_BUFFER_BIT;
        info.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
        vkCheck(vkCreateBuffer(device, &info, nullptr, &b.handle), "vkCreateBuffer");
        VkMemoryRequirements req{};
        vkGetBufferMemoryRequirements(device, b.handle, &req);
        VkMemoryAllocateInfo alloc{};
        alloc.sType = VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO;
        alloc.allocationSize = req.size;
        alloc.memoryTypeIndex = memoryType(req.memoryTypeBits);
        vkCheck(vkAllocateMemory(device, &alloc, nullptr, &b.memory), "vkAllocateMemory");
        vkCheck(vkBindBufferMemory(device, b.handle, b.memory, 0), "vkBindBufferMemory");
        vkCheck(vkMapMemory(device, b.memory, 0, b.size, 0, &b.mapped), "vkMapMemory");
        std::memset(b.mapped, 0, static_cast<size_t>(b.size));
        if (source && byteCount) std::memcpy(b.mapped, source, byteCount);
        buffers.push_back(b);
        return b;
    }

    template <typename T> Buffer make(const std::vector<T>& values) {
        return makeBuffer(values.empty() ? nullptr : values.data(), values.size() * sizeof(T));
    }

    VkShaderModule shader(const std::vector<uint32_t>& code) {
        VkShaderModuleCreateInfo info{};
        info.sType = VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO;
        info.codeSize = code.size() * sizeof(uint32_t);
        info.pCode = code.data();
        VkShaderModule result = VK_NULL_HANDLE;
        vkCheck(vkCreateShaderModule(device, &info, nullptr, &result), "vkCreateShaderModule");
        return result;
    }

    VkPipeline pipeline(const std::vector<uint32_t>& code) {
        VkShaderModule module = shader(code);
        VkPipelineShaderStageCreateInfo stage{};
        stage.sType = VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO;
        stage.stage = VK_SHADER_STAGE_COMPUTE_BIT;
        stage.module = module;
        stage.pName = "main";
        VkComputePipelineCreateInfo info{};
        info.sType = VK_STRUCTURE_TYPE_COMPUTE_PIPELINE_CREATE_INFO;
        info.stage = stage;
        info.layout = pipelineLayout;
        VkPipeline result = VK_NULL_HANDLE;
        const VkResult status = vkCreateComputePipelines(device, VK_NULL_HANDLE, 1, &info, nullptr, &result);
        vkDestroyShaderModule(device, module, nullptr);
        vkCheck(status, "vkCreateComputePipelines");
        return result;
    }

    void initialize() {
        VkApplicationInfo app{};
        app.sType = VK_STRUCTURE_TYPE_APPLICATION_INFO;
        app.pApplicationName = "BRAT Matter GPU";
        app.applicationVersion = 1;
        app.pEngineName = "BRAT Vulkan Compute";
        app.engineVersion = 1;
        app.apiVersion = VK_API_VERSION_1_0;
        VkInstanceCreateInfo instanceInfo{};
        instanceInfo.sType = VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO;
        instanceInfo.pApplicationInfo = &app;
        vkCheck(vkCreateInstance(&instanceInfo, nullptr, &instance), "vkCreateInstance");

        uint32_t count = 0;
        vkCheck(vkEnumeratePhysicalDevices(instance, &count, nullptr), "vkEnumeratePhysicalDevices(count)");
        if (!count) throw std::runtime_error("No Vulkan physical device");
        std::vector<VkPhysicalDevice> devices(count);
        vkCheck(vkEnumeratePhysicalDevices(instance, &count, devices.data()), "vkEnumeratePhysicalDevices");
        for (auto candidate : devices) {
            uint32_t familiesCount = 0;
            vkGetPhysicalDeviceQueueFamilyProperties(candidate, &familiesCount, nullptr);
            std::vector<VkQueueFamilyProperties> families(familiesCount);
            vkGetPhysicalDeviceQueueFamilyProperties(candidate, &familiesCount, families.data());
            for (uint32_t i = 0; i < familiesCount; ++i) {
                if (families[i].queueCount && (families[i].queueFlags & VK_QUEUE_COMPUTE_BIT)) {
                    physical = candidate;
                    queueFamily = i;
                    break;
                }
            }
            if (physical != VK_NULL_HANDLE) break;
        }
        if (physical == VK_NULL_HANDLE) throw std::runtime_error("No Vulkan compute queue");
        const float priority = 1.0f;
        VkDeviceQueueCreateInfo queueInfo{};
        queueInfo.sType = VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO;
        queueInfo.queueFamilyIndex = queueFamily;
        queueInfo.queueCount = 1;
        queueInfo.pQueuePriorities = &priority;
        VkDeviceCreateInfo deviceInfo{};
        deviceInfo.sType = VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO;
        deviceInfo.queueCreateInfoCount = 1;
        deviceInfo.pQueueCreateInfos = &queueInfo;
        vkCheck(vkCreateDevice(physical, &deviceInfo, nullptr, &device), "vkCreateDevice");
        vkGetDeviceQueue(device, queueFamily, 0, &queue);
        if (!queue) throw std::runtime_error("Vulkan compute queue is null");

        VkDescriptorSetLayoutBinding bindings[16]{};
        for (uint32_t i = 0; i < 16; ++i) {
            bindings[i].binding = i;
            bindings[i].descriptorType = VK_DESCRIPTOR_TYPE_STORAGE_BUFFER;
            bindings[i].descriptorCount = 1;
            bindings[i].stageFlags = VK_SHADER_STAGE_COMPUTE_BIT;
        }
        VkDescriptorSetLayoutCreateInfo layoutInfo{};
        layoutInfo.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO;
        layoutInfo.bindingCount = 16;
        layoutInfo.pBindings = bindings;
        vkCheck(vkCreateDescriptorSetLayout(device, &layoutInfo, nullptr, &descriptorLayout),
                "vkCreateDescriptorSetLayout");
        VkPushConstantRange push{};
        push.stageFlags = VK_SHADER_STAGE_COMPUTE_BIT;
        push.offset = 0;
        push.size = 12;
        VkPipelineLayoutCreateInfo pipelineLayoutInfo{};
        pipelineLayoutInfo.sType = VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO;
        pipelineLayoutInfo.setLayoutCount = 1;
        pipelineLayoutInfo.pSetLayouts = &descriptorLayout;
        pipelineLayoutInfo.pushConstantRangeCount = 1;
        pipelineLayoutInfo.pPushConstantRanges = &push;
        vkCheck(vkCreatePipelineLayout(device, &pipelineLayoutInfo, nullptr, &pipelineLayout),
                "vkCreatePipelineLayout");

        VkDescriptorPoolSize poolSize{};
        poolSize.type = VK_DESCRIPTOR_TYPE_STORAGE_BUFFER;
        poolSize.descriptorCount = 48;
        VkDescriptorPoolCreateInfo poolInfo{};
        poolInfo.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO;
        poolInfo.maxSets = 3;
        poolInfo.poolSizeCount = 1;
        poolInfo.pPoolSizes = &poolSize;
        vkCheck(vkCreateDescriptorPool(device, &poolInfo, nullptr, &descriptorPool),
                "vkCreateDescriptorPool");

        VkCommandPoolCreateInfo commandPoolInfo{};
        commandPoolInfo.sType = VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO;
        commandPoolInfo.flags = VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT;
        commandPoolInfo.queueFamilyIndex = queueFamily;
        vkCheck(vkCreateCommandPool(device, &commandPoolInfo, nullptr, &commandPool),
                "vkCreateCommandPool");
        VkCommandBufferAllocateInfo commandAlloc{};
        commandAlloc.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO;
        commandAlloc.commandPool = commandPool;
        commandAlloc.level = VK_COMMAND_BUFFER_LEVEL_PRIMARY;
        commandAlloc.commandBufferCount = 1;
        vkCheck(vkAllocateCommandBuffers(device, &commandAlloc, &commandBuffer),
                "vkAllocateCommandBuffers");
        VkFenceCreateInfo fenceInfo{};
        fenceInfo.sType = VK_STRUCTURE_TYPE_FENCE_CREATE_INFO;
        vkCheck(vkCreateFence(device, &fenceInfo, nullptr, &fence), "vkCreateFence");
    }

    void updateSet(VkDescriptorSet set, const std::vector<Buffer>& selected) {
        VkDescriptorBufferInfo infos[16]{};
        VkWriteDescriptorSet writes[16]{};
        for (uint32_t i = 0; i < 16; ++i) {
            infos[i].buffer = selected[i].handle;
            infos[i].offset = 0;
            infos[i].range = selected[i].size;
            writes[i].sType = VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
            writes[i].dstSet = set;
            writes[i].dstBinding = i;
            writes[i].descriptorCount = 1;
            writes[i].descriptorType = VK_DESCRIPTOR_TYPE_STORAGE_BUFFER;
            writes[i].pBufferInfo = &infos[i];
        }
        vkUpdateDescriptorSets(device, 16, writes, 0, nullptr);
    }

    VkDescriptorSet allocateSet() {
        VkDescriptorSetAllocateInfo info{};
        info.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO;
        info.descriptorPool = descriptorPool;
        info.descriptorSetCount = 1;
        info.pSetLayouts = &descriptorLayout;
        VkDescriptorSet set = VK_NULL_HANDLE;
        vkCheck(vkAllocateDescriptorSets(device, &info, &set), "vkAllocateDescriptorSets");
        return set;
    }

    void barrier(VkAccessFlags src, VkAccessFlags dst, VkPipelineStageFlags srcStage,
                 VkPipelineStageFlags dstStage) {
        VkMemoryBarrier memory{};
        memory.sType = VK_STRUCTURE_TYPE_MEMORY_BARRIER;
        memory.srcAccessMask = src;
        memory.dstAccessMask = dst;
        vkCmdPipelineBarrier(commandBuffer, srcStage, dstStage, 0, 1, &memory,
                             0, nullptr, 0, nullptr);
    }

    void destroy() {
        if (device) vkDeviceWaitIdle(device);
        for (auto& b : buffers) {
            if (b.mapped && b.memory) vkUnmapMemory(device, b.memory);
            if (b.handle) vkDestroyBuffer(device, b.handle, nullptr);
            if (b.memory) vkFreeMemory(device, b.memory, nullptr);
        }
        buffers.clear();
        if (fence) vkDestroyFence(device, fence, nullptr);
        if (commandPool) vkDestroyCommandPool(device, commandPool, nullptr);
        if (volumePipeline) vkDestroyPipeline(device, volumePipeline, nullptr);
        if (forcePipeline) vkDestroyPipeline(device, forcePipeline, nullptr);
        if (integratePipeline) vkDestroyPipeline(device, integratePipeline, nullptr);
        if (descriptorPool) vkDestroyDescriptorPool(device, descriptorPool, nullptr);
        if (pipelineLayout) vkDestroyPipelineLayout(device, pipelineLayout, nullptr);
        if (descriptorLayout) vkDestroyDescriptorSetLayout(device, descriptorLayout, nullptr);
        if (device) vkDestroyDevice(device, nullptr);
        if (instance) vkDestroyInstance(instance, nullptr);
        device = VK_NULL_HANDLE;
        instance = VK_NULL_HANDLE;
    }
};
}

extern "C" JNIEXPORT jfloatArray JNICALL
Java_com_bratai_assistant_graphics_matter_VulkanMatterCompute_nativeSolve(
    JNIEnv* env, jobject,
    jbyteArray volumeShaderBytes, jbyteArray forceShaderBytes, jbyteArray integrateShaderBytes,
    jfloatArray restPositionsArray, jfloatArray restNormalsArray, jfloatArray massesArray,
    jintArray edgeIndicesArray, jfloatArray edgeWeightsArray, jintArray edgeOffsetsArray,
    jintArray edgeReferencesArray, jintArray triangleIndicesArray, jintArray triangleOffsetsArray,
    jintArray triangleReferencesArray, jfloatArray positionsArray, jfloatArray velocitiesArray,
    jfloatArray contactsArray, jfloatArray contactPressureArray, jfloatArray materialArray,
    jfloat signedRestVolume, jfloat deltaSeconds, jint substeps) {
    auto throwError = [&](const std::string& message) {
        jclass cls = env->FindClass("java/lang/IllegalStateException");
        if (cls) env->ThrowNew(cls, message.c_str());
    };
    MatterVk vk;
    try {
        auto volumeCode = readShader(env, volumeShaderBytes, "volume");
        auto forceCode = readShader(env, forceShaderBytes, "force");
        auto integrateCode = readShader(env, integrateShaderBytes, "integrate");
        auto restPositions = readArray<float>(env, restPositionsArray, "restPositions");
        auto restNormals = readArray<float>(env, restNormalsArray, "restNormals");
        auto masses = readArray<float>(env, massesArray, "masses");
        auto edgeIndices = readArray<int32_t>(env, edgeIndicesArray, "edgeIndices");
        auto edgeWeights = readArray<float>(env, edgeWeightsArray, "edgeWeights");
        auto edgeOffsets = readArray<int32_t>(env, edgeOffsetsArray, "edgeOffsets");
        auto edgeReferences = readArray<int32_t>(env, edgeReferencesArray, "edgeReferences");
        auto triangleIndices = readArray<int32_t>(env, triangleIndicesArray, "triangleIndices");
        auto triangleOffsets = readArray<int32_t>(env, triangleOffsetsArray, "triangleOffsets");
        auto triangleReferences = readArray<int32_t>(env, triangleReferencesArray, "triangleReferences");
        auto positions = readArray<float>(env, positionsArray, "positions");
        auto velocities = readArray<float>(env, velocitiesArray, "velocities");
        auto contacts = readArray<float>(env, contactsArray, "contacts");
        auto contactPressure = readArray<float>(env, contactPressureArray, "contactPressure");
        auto material = readArray<float>(env, materialArray, "material");
        if (positions.empty() || positions.size() % 3 || velocities.size() != positions.size() ||
            restPositions.size() != positions.size() || restNormals.size() != positions.size() ||
            masses.size() * 3 != positions.size() || material.size() < 6 ||
            triangleIndices.empty() || triangleIndices.size() % 3 || substeps <= 0 ||
            deltaSeconds <= 0.0f) throw std::runtime_error("Invalid Vulkan matter frame dimensions");
        const uint32_t nodes = static_cast<uint32_t>(masses.size());
        const uint32_t triangleCount = static_cast<uint32_t>(triangleIndices.size() / 3);
        if (contacts.size() % 4 || contactPressure.size() * 4 != contacts.size())
            throw std::runtime_error("Invalid Vulkan contact arrays");

        vk.initialize();
        Buffer bRest = vk.make(restPositions);
        Buffer bNormals = vk.make(restNormals);
        Buffer bMass = vk.make(masses);
        Buffer bEdgeIndices = vk.make(edgeIndices);
        Buffer bEdgeWeights = vk.make(edgeWeights);
        Buffer bEdgeOffsets = vk.make(edgeOffsets);
        Buffer bEdgeRefs = vk.make(edgeReferences);
        Buffer bTriIndices = vk.make(triangleIndices);
        Buffer bTriOffsets = vk.make(triangleOffsets);
        Buffer bTriRefs = vk.make(triangleReferences);
        Buffer bPositions = vk.make(positions);
        Buffer bVelocities = vk.make(velocities);
        Buffer bContacts = vk.make(contacts);
        Buffer bContactPressure = vk.make(contactPressure);
        Buffer bMaterial = vk.make(material);
        std::vector<float> zeros(positions.size(), 0.0f);
        Buffer bForces = vk.make(zeros);
        std::vector<float> zeroVolume(1, 0.0f);
        Buffer bVolume = vk.make(zeroVolume);

        vk.volumePipeline = vk.pipeline(volumeCode);
        vk.forcePipeline = vk.pipeline(forceCode);
        vk.integratePipeline = vk.pipeline(integrateCode);

        std::vector<Buffer> volumeBindings(16, bVolume);
        volumeBindings[0] = bPositions;
        volumeBindings[1] = bTriIndices;
        volumeBindings[2] = bVolume;
        std::vector<Buffer> forceBindings(16, bVolume);
        forceBindings[0] = bRest; forceBindings[1] = bNormals;
        forceBindings[2] = bEdgeIndices; forceBindings[3] = bEdgeWeights;
        forceBindings[4] = bEdgeOffsets; forceBindings[5] = bEdgeRefs;
        forceBindings[6] = bTriIndices; forceBindings[7] = bTriOffsets;
        forceBindings[8] = bTriRefs; forceBindings[9] = bPositions;
        forceBindings[10] = bVelocities; forceBindings[11] = bContacts;
        forceBindings[12] = bContactPressure; forceBindings[13] = bMaterial;
        forceBindings[14] = bVolume; forceBindings[15] = bForces;
        std::vector<Buffer> integrateBindings(16, bVolume);
        integrateBindings[0] = bRest; integrateBindings[1] = bMass;
        integrateBindings[2] = bForces; integrateBindings[3] = bPositions;
        integrateBindings[4] = bVelocities; integrateBindings[5] = bMaterial;

        VkDescriptorSet volumeSet = vk.allocateSet();
        VkDescriptorSet forceSet = vk.allocateSet();
        VkDescriptorSet integrateSet = vk.allocateSet();
        vk.updateSet(volumeSet, volumeBindings);
        vk.updateSet(forceSet, forceBindings);
        vk.updateSet(integrateSet, integrateBindings);

        VkCommandBufferBeginInfo begin{};
        begin.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO;
        begin.flags = VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT;
        vkCheck(vkBeginCommandBuffer(vk.commandBuffer, &begin), "vkBeginCommandBuffer");
        const uint32_t volumeGroups = 1;
        const uint32_t nodeGroups = (nodes + 63u) / 64u;
        struct VolumePush { uint32_t triangleCount; } volumePush{triangleCount};
        struct ForcePush { uint32_t nodeCount; uint32_t contactCount; float restVolume; }
            forcePush{nodes, static_cast<uint32_t>(contactPressure.size()), signedRestVolume};
        struct IntegratePush { uint32_t nodeCount; float dt; } integratePush{nodes, deltaSeconds};

        for (jint step = 0; step < substeps; ++step) {
            vkCmdBindPipeline(vk.commandBuffer, VK_PIPELINE_BIND_POINT_COMPUTE, vk.volumePipeline);
            vkCmdBindDescriptorSets(vk.commandBuffer, VK_PIPELINE_BIND_POINT_COMPUTE,
                vk.pipelineLayout, 0, 1, &volumeSet, 0, nullptr);
            vkCmdPushConstants(vk.commandBuffer, vk.pipelineLayout, VK_SHADER_STAGE_COMPUTE_BIT,
                0, sizeof(volumePush), &volumePush);
            vkCmdDispatch(vk.commandBuffer, volumeGroups, 1, 1);
            vk.barrier(VK_ACCESS_SHADER_WRITE_BIT, VK_ACCESS_SHADER_READ_BIT,
                       VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT);

            vkCmdBindPipeline(vk.commandBuffer, VK_PIPELINE_BIND_POINT_COMPUTE, vk.forcePipeline);
            vkCmdBindDescriptorSets(vk.commandBuffer, VK_PIPELINE_BIND_POINT_COMPUTE,
                vk.pipelineLayout, 0, 1, &forceSet, 0, nullptr);
            vkCmdPushConstants(vk.commandBuffer, vk.pipelineLayout, VK_SHADER_STAGE_COMPUTE_BIT,
                0, sizeof(forcePush), &forcePush);
            vkCmdDispatch(vk.commandBuffer, nodeGroups, 1, 1);
            vk.barrier(VK_ACCESS_SHADER_WRITE_BIT, VK_ACCESS_SHADER_READ_BIT,
                       VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT);

            vkCmdBindPipeline(vk.commandBuffer, VK_PIPELINE_BIND_POINT_COMPUTE, vk.integratePipeline);
            vkCmdBindDescriptorSets(vk.commandBuffer, VK_PIPELINE_BIND_POINT_COMPUTE,
                vk.pipelineLayout, 0, 1, &integrateSet, 0, nullptr);
            vkCmdPushConstants(vk.commandBuffer, vk.pipelineLayout, VK_SHADER_STAGE_COMPUTE_BIT,
                0, sizeof(integratePush), &integratePush);
            vkCmdDispatch(vk.commandBuffer, nodeGroups, 1, 1);
            vk.barrier(VK_ACCESS_SHADER_WRITE_BIT,
                       VK_ACCESS_SHADER_READ_BIT | VK_ACCESS_HOST_READ_BIT,
                       VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,
                       VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT | VK_PIPELINE_STAGE_HOST_BIT);
        }
        vkCheck(vkEndCommandBuffer(vk.commandBuffer), "vkEndCommandBuffer");
        VkSubmitInfo submit{};
        submit.sType = VK_STRUCTURE_TYPE_SUBMIT_INFO;
        submit.commandBufferCount = 1;
        submit.pCommandBuffers = &vk.commandBuffer;
        vkCheck(vkQueueSubmit(vk.queue, 1, &submit, vk.fence), "vkQueueSubmit");
        vkCheck(vkWaitForFences(vk.device, 1, &vk.fence, VK_TRUE, UINT64_MAX), "vkWaitForFences");

        std::vector<float> output;
        output.reserve(positions.size() * 2);
        const auto* finalPositions = static_cast<const float*>(bPositions.mapped);
        const auto* finalVelocities = static_cast<const float*>(bVelocities.mapped);
        output.insert(output.end(), finalPositions, finalPositions + positions.size());
        output.insert(output.end(), finalVelocities, finalVelocities + velocities.size());
        jfloatArray result = env->NewFloatArray(static_cast<jsize>(output.size()));
        if (!result) throw std::runtime_error("Could not allocate Vulkan matter result array");
        env->SetFloatArrayRegion(result, 0, static_cast<jsize>(output.size()), output.data());
        if (env->ExceptionCheck()) throw std::runtime_error("Could not return Vulkan matter result");
        vk.destroy();
        return result;
    } catch (const std::exception& error) {
        vk.destroy();
        throwError(error.what());
        return nullptr;
    }
}