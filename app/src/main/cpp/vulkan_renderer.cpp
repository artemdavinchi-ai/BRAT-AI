#include <jni.h>
#include <android/native_window_jni.h>
#include <vulkan/vulkan.h>
#include <vulkan/vulkan_android.h>

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <stdexcept>
#include <string>
#include <vector>

namespace {

void requireVk(VkResult result, const char* operation) {
    if (result != VK_SUCCESS) {
        throw std::runtime_error(std::string(operation) + " failed: VkResult " +
                                 std::to_string(static_cast<int>(result)));
    }
}

std::vector<uint32_t> readSpirv(JNIEnv* env, jbyteArray bytes, const char* label) {
    if (bytes == nullptr) throw std::runtime_error(std::string(label) + " shader is null");
    const jsize length = env->GetArrayLength(bytes);
    if (length <= 0 || (length % 4) != 0) {
        throw std::runtime_error(std::string(label) + " shader has invalid SPIR-V byte length");
    }
    std::vector<uint32_t> code(static_cast<size_t>(length) / 4);
    env->GetByteArrayRegion(bytes, 0, length, reinterpret_cast<jbyte*>(code.data()));
    if (env->ExceptionCheck()) throw std::runtime_error("Could not read shader byte array");
    if (code.empty() || code[0] != 0x07230203u) {
        throw std::runtime_error(std::string(label) + " shader is not SPIR-V");
    }
    return code;
}

struct VulkanOrbRenderer {
    ANativeWindow* window = nullptr;
    VkInstance instance = VK_NULL_HANDLE;
    VkSurfaceKHR surface = VK_NULL_HANDLE;
    VkPhysicalDevice physicalDevice = VK_NULL_HANDLE;
    VkDevice device = VK_NULL_HANDLE;
    uint32_t queueFamily = 0;
    VkQueue queue = VK_NULL_HANDLE;

    VkSwapchainKHR swapchain = VK_NULL_HANDLE;
    VkFormat swapchainFormat = VK_FORMAT_UNDEFINED;
    VkExtent2D extent{};
    std::vector<VkImage> images;
    std::vector<VkImageView> imageViews;
    VkRenderPass renderPass = VK_NULL_HANDLE;
    VkPipelineLayout pipelineLayout = VK_NULL_HANDLE;
    VkPipeline graphicsPipeline = VK_NULL_HANDLE;
    std::vector<VkFramebuffer> framebuffers;

    VkBuffer vertexBuffer = VK_NULL_HANDLE;
    VkDeviceMemory vertexMemory = VK_NULL_HANDLE;
    VkBuffer restBuffer = VK_NULL_HANDLE;
    VkDeviceMemory restMemory = VK_NULL_HANDLE;
    VkDescriptorSetLayout computeDescriptorLayout = VK_NULL_HANDLE;
    VkPipelineLayout computePipelineLayout = VK_NULL_HANDLE;
    VkPipeline computePipeline = VK_NULL_HANDLE;
    VkDescriptorPool computeDescriptorPool = VK_NULL_HANDLE;
    VkDescriptorSet computeDescriptorSet = VK_NULL_HANDLE;
    uint32_t vertexCount = 0;
    VkBuffer indexBuffer = VK_NULL_HANDLE;
    VkDeviceMemory indexMemory = VK_NULL_HANDLE;
    uint32_t indexCount = 0;

    VkCommandPool commandPool = VK_NULL_HANDLE;
    VkCommandBuffer commandBuffer = VK_NULL_HANDLE;
    VkSemaphore imageAvailable = VK_NULL_HANDLE;
    std::vector<VkSemaphore> renderFinishedSemaphores;
    VkFence inFlight = VK_NULL_HANDLE;
    bool initialized = false;

    explicit VulkanOrbRenderer(ANativeWindow* nativeWindow) : window(nativeWindow) {}

    uint32_t findMemoryType(uint32_t typeBits, VkMemoryPropertyFlags required) {
        VkPhysicalDeviceMemoryProperties properties{};
        vkGetPhysicalDeviceMemoryProperties(physicalDevice, &properties);
        for (uint32_t i = 0; i < properties.memoryTypeCount; ++i) {
            if ((typeBits & (1u << i)) != 0 &&
                (properties.memoryTypes[i].propertyFlags & required) == required) {
                return i;
            }
        }
        throw std::runtime_error("No Vulkan memory type satisfies requested flags");
    }

    void createHostBuffer(VkDeviceSize size, VkBufferUsageFlags usage,
                          const void* source, VkBuffer& buffer, VkDeviceMemory& memory) {
        VkBufferCreateInfo bufferInfo{};
        bufferInfo.sType = VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO;
        bufferInfo.size = size;
        bufferInfo.usage = usage;
        bufferInfo.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
        requireVk(vkCreateBuffer(device, &bufferInfo, nullptr, &buffer), "vkCreateBuffer");

        VkMemoryRequirements requirements{};
        vkGetBufferMemoryRequirements(device, buffer, &requirements);
        VkMemoryAllocateInfo allocation{};
        allocation.sType = VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO;
        allocation.allocationSize = requirements.size;
        allocation.memoryTypeIndex = findMemoryType(
            requirements.memoryTypeBits,
            VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT
        );
        requireVk(vkAllocateMemory(device, &allocation, nullptr, &memory), "vkAllocateMemory");
        requireVk(vkBindBufferMemory(device, buffer, memory, 0), "vkBindBufferMemory");

        void* mapped = nullptr;
        requireVk(vkMapMemory(device, memory, 0, size, 0, &mapped), "vkMapMemory");
        std::memcpy(mapped, source, static_cast<size_t>(size));
        vkUnmapMemory(device, memory);
    }

    void createStaticSphere() {
        constexpr uint32_t latitude = 32;
        constexpr uint32_t longitude = 64;
        std::vector<float> vertices;
        vertices.reserve((latitude + 1) * (longitude + 1) * 4);
        for (uint32_t y = 0; y <= latitude; ++y) {
            const float v = static_cast<float>(y) / static_cast<float>(latitude);
            const float theta = v * 3.14159265358979323846f;
            for (uint32_t x = 0; x <= longitude; ++x) {
                const float u = static_cast<float>(x) / static_cast<float>(longitude);
                const float phi = u * 6.28318530717958647692f;
                const float sx = std::sin(theta) * std::cos(phi);
                const float sy = std::cos(theta);
                const float sz = std::sin(theta) * std::sin(phi);
                vertices.push_back(sx * 0.72f);
                vertices.push_back(sy * 0.72f);
                vertices.push_back(sz * 0.72f);
                vertices.push_back(1.0f);
            }
        }

        std::vector<uint32_t> indices;
        indices.reserve(latitude * longitude * 6);
        for (uint32_t y = 0; y < latitude; ++y) {
            for (uint32_t x = 0; x < longitude; ++x) {
                const uint32_t a = y * (longitude + 1) + x;
                const uint32_t b = a + longitude + 1;
                indices.push_back(a);
                indices.push_back(b);
                indices.push_back(a + 1);
                indices.push_back(a + 1);
                indices.push_back(b);
                indices.push_back(b + 1);
            }
        }
        vertexCount = static_cast<uint32_t>(vertices.size() / 4);
        indexCount = static_cast<uint32_t>(indices.size());
        createHostBuffer(vertices.size() * sizeof(float),
                         VK_BUFFER_USAGE_VERTEX_BUFFER_BIT | VK_BUFFER_USAGE_STORAGE_BUFFER_BIT,
                         vertices.data(), vertexBuffer, vertexMemory);
        createHostBuffer(vertices.size() * sizeof(float), VK_BUFFER_USAGE_STORAGE_BUFFER_BIT,
                         vertices.data(), restBuffer, restMemory);
        createHostBuffer(indices.size() * sizeof(uint32_t), VK_BUFFER_USAGE_INDEX_BUFFER_BIT,
                         indices.data(), indexBuffer, indexMemory);
    }


    void createComputePipeline(const std::vector<uint32_t>& computeCode) {
        VkDescriptorSetLayoutBinding bindings[2]{};
        for (uint32_t i = 0; i < 2; ++i) {
            bindings[i].binding = i;
            bindings[i].descriptorType = VK_DESCRIPTOR_TYPE_STORAGE_BUFFER;
            bindings[i].descriptorCount = 1;
            bindings[i].stageFlags = VK_SHADER_STAGE_COMPUTE_BIT;
        }
        VkDescriptorSetLayoutCreateInfo descriptorLayoutInfo{};
        descriptorLayoutInfo.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO;
        descriptorLayoutInfo.bindingCount = 2;
        descriptorLayoutInfo.pBindings = bindings;
        requireVk(vkCreateDescriptorSetLayout(device, &descriptorLayoutInfo, nullptr,
                                              &computeDescriptorLayout),
                  "vkCreateDescriptorSetLayout(compute)");

        VkPushConstantRange pushRange{};
        pushRange.stageFlags = VK_SHADER_STAGE_COMPUTE_BIT;
        pushRange.offset = 0;
        pushRange.size = 8;
        VkPipelineLayoutCreateInfo layoutInfo{};
        layoutInfo.sType = VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO;
        layoutInfo.setLayoutCount = 1;
        layoutInfo.pSetLayouts = &computeDescriptorLayout;
        layoutInfo.pushConstantRangeCount = 1;
        layoutInfo.pPushConstantRanges = &pushRange;
        requireVk(vkCreatePipelineLayout(device, &layoutInfo, nullptr, &computePipelineLayout),
                  "vkCreatePipelineLayout(compute)");

        VkShaderModule shader = createShader(computeCode);
        VkPipelineShaderStageCreateInfo stage{};
        stage.sType = VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO;
        stage.stage = VK_SHADER_STAGE_COMPUTE_BIT;
        stage.module = shader;
        stage.pName = "main";
        VkComputePipelineCreateInfo pipelineInfo{};
        pipelineInfo.sType = VK_STRUCTURE_TYPE_COMPUTE_PIPELINE_CREATE_INFO;
        pipelineInfo.stage = stage;
        pipelineInfo.layout = computePipelineLayout;
        const VkResult pipelineResult = vkCreateComputePipelines(
            device, VK_NULL_HANDLE, 1, &pipelineInfo, nullptr, &computePipeline);
        vkDestroyShaderModule(device, shader, nullptr);
        requireVk(pipelineResult, "vkCreateComputePipelines");

        VkDescriptorPoolSize poolSize{};
        poolSize.type = VK_DESCRIPTOR_TYPE_STORAGE_BUFFER;
        poolSize.descriptorCount = 2;
        VkDescriptorPoolCreateInfo poolInfo{};
        poolInfo.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO;
        poolInfo.maxSets = 1;
        poolInfo.poolSizeCount = 1;
        poolInfo.pPoolSizes = &poolSize;
        requireVk(vkCreateDescriptorPool(device, &poolInfo, nullptr, &computeDescriptorPool),
                  "vkCreateDescriptorPool(compute)");

        VkDescriptorSetAllocateInfo allocateInfo{};
        allocateInfo.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO;
        allocateInfo.descriptorPool = computeDescriptorPool;
        allocateInfo.descriptorSetCount = 1;
        allocateInfo.pSetLayouts = &computeDescriptorLayout;
        requireVk(vkAllocateDescriptorSets(device, &allocateInfo, &computeDescriptorSet),
                  "vkAllocateDescriptorSets(compute)");

        const VkDeviceSize bufferBytes = static_cast<VkDeviceSize>(vertexCount) * sizeof(float) * 4;
        VkDescriptorBufferInfo restInfo{restBuffer, 0, bufferBytes};
        VkDescriptorBufferInfo currentInfo{vertexBuffer, 0, bufferBytes};
        VkWriteDescriptorSet writes[2]{};
        writes[0].sType = VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
        writes[0].dstSet = computeDescriptorSet;
        writes[0].dstBinding = 0;
        writes[0].descriptorCount = 1;
        writes[0].descriptorType = VK_DESCRIPTOR_TYPE_STORAGE_BUFFER;
        writes[0].pBufferInfo = &restInfo;
        writes[1].sType = VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
        writes[1].dstSet = computeDescriptorSet;
        writes[1].dstBinding = 1;
        writes[1].descriptorCount = 1;
        writes[1].descriptorType = VK_DESCRIPTOR_TYPE_STORAGE_BUFFER;
        writes[1].pBufferInfo = &currentInfo;
        vkUpdateDescriptorSets(device, 2, writes, 0, nullptr);
    }

    void createInstanceAndSurface() {
        const char* extensions[] = {
            VK_KHR_SURFACE_EXTENSION_NAME,
            VK_KHR_ANDROID_SURFACE_EXTENSION_NAME
        };
        VkApplicationInfo app{};
        app.sType = VK_STRUCTURE_TYPE_APPLICATION_INFO;
        app.pApplicationName = "BRAT AI";
        app.applicationVersion = 1;
        app.pEngineName = "BRAT Vulkan Graphics";
        app.engineVersion = 1;
        app.apiVersion = VK_API_VERSION_1_0;

        VkInstanceCreateInfo info{};
        info.sType = VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO;
        info.pApplicationInfo = &app;
        info.enabledExtensionCount = 2;
        info.ppEnabledExtensionNames = extensions;
        requireVk(vkCreateInstance(&info, nullptr, &instance), "vkCreateInstance");

        VkAndroidSurfaceCreateInfoKHR surfaceInfo{};
        surfaceInfo.sType = VK_STRUCTURE_TYPE_ANDROID_SURFACE_CREATE_INFO_KHR;
        surfaceInfo.window = window;
        requireVk(vkCreateAndroidSurfaceKHR(instance, &surfaceInfo, nullptr, &surface),
                  "vkCreateAndroidSurfaceKHR");
    }

    void createDevice() {
        uint32_t count = 0;
        requireVk(vkEnumeratePhysicalDevices(instance, &count, nullptr),
                  "vkEnumeratePhysicalDevices(count)");
        if (count == 0) throw std::runtime_error("No Vulkan physical device found");
        std::vector<VkPhysicalDevice> devices(count);
        requireVk(vkEnumeratePhysicalDevices(instance, &count, devices.data()),
                  "vkEnumeratePhysicalDevices(list)");

        for (VkPhysicalDevice candidate : devices) {
            uint32_t familyCount = 0;
            vkGetPhysicalDeviceQueueFamilyProperties(candidate, &familyCount, nullptr);
            std::vector<VkQueueFamilyProperties> families(familyCount);
            vkGetPhysicalDeviceQueueFamilyProperties(candidate, &familyCount, families.data());
            for (uint32_t family = 0; family < familyCount; ++family) {
                if (families[family].queueCount == 0 ||
                    (families[family].queueFlags & VK_QUEUE_GRAPHICS_BIT) == 0 ||
                    (families[family].queueFlags & VK_QUEUE_COMPUTE_BIT) == 0) continue;
                VkBool32 present = VK_FALSE;
                requireVk(vkGetPhysicalDeviceSurfaceSupportKHR(candidate, family, surface, &present),
                          "vkGetPhysicalDeviceSurfaceSupportKHR");
                if (present == VK_TRUE) {
                    physicalDevice = candidate;
                    queueFamily = family;
                    break;
                }
            }
            if (physicalDevice != VK_NULL_HANDLE) break;
        }
        if (physicalDevice == VK_NULL_HANDLE) {
            throw std::runtime_error("No Vulkan queue supports both graphics and Android surface presentation");
        }

        const float priority = 1.0f;
        VkDeviceQueueCreateInfo queueInfo{};
        queueInfo.sType = VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO;
        queueInfo.queueFamilyIndex = queueFamily;
        queueInfo.queueCount = 1;
        queueInfo.pQueuePriorities = &priority;
        const char* deviceExtensions[] = { VK_KHR_SWAPCHAIN_EXTENSION_NAME };
        VkDeviceCreateInfo deviceInfo{};
        deviceInfo.sType = VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO;
        deviceInfo.queueCreateInfoCount = 1;
        deviceInfo.pQueueCreateInfos = &queueInfo;
        deviceInfo.enabledExtensionCount = 1;
        deviceInfo.ppEnabledExtensionNames = deviceExtensions;
        requireVk(vkCreateDevice(physicalDevice, &deviceInfo, nullptr, &device), "vkCreateDevice");
        vkGetDeviceQueue(device, queueFamily, 0, &queue);
        if (queue == VK_NULL_HANDLE) throw std::runtime_error("Vulkan graphics queue is null");
    }

    VkSurfaceFormatKHR chooseSurfaceFormat(const std::vector<VkSurfaceFormatKHR>& formats) {
        for (const auto& format : formats) {
            if (format.format == VK_FORMAT_B8G8R8A8_UNORM &&
                format.colorSpace == VK_COLOR_SPACE_SRGB_NONLINEAR_KHR) return format;
        }
        return formats.front();
    }

    VkShaderModule createShader(const std::vector<uint32_t>& code) {
        VkShaderModuleCreateInfo info{};
        info.sType = VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO;
        info.codeSize = code.size() * sizeof(uint32_t);
        info.pCode = code.data();
        VkShaderModule shader = VK_NULL_HANDLE;
        requireVk(vkCreateShaderModule(device, &info, nullptr, &shader), "vkCreateShaderModule");
        return shader;
    }

    void createSwapchain(uint32_t requestedWidth, uint32_t requestedHeight,
                         const std::vector<uint32_t>& vertexCode,
                         const std::vector<uint32_t>& fragmentCode) {
        VkSurfaceCapabilitiesKHR capabilities{};
        requireVk(vkGetPhysicalDeviceSurfaceCapabilitiesKHR(physicalDevice, surface, &capabilities),
                  "vkGetPhysicalDeviceSurfaceCapabilitiesKHR");
        uint32_t formatCount = 0;
        requireVk(vkGetPhysicalDeviceSurfaceFormatsKHR(physicalDevice, surface, &formatCount, nullptr),
                  "vkGetPhysicalDeviceSurfaceFormatsKHR(count)");
        if (formatCount == 0) throw std::runtime_error("Android surface exposes no Vulkan formats");
        std::vector<VkSurfaceFormatKHR> formats(formatCount);
        requireVk(vkGetPhysicalDeviceSurfaceFormatsKHR(physicalDevice, surface, &formatCount, formats.data()),
                  "vkGetPhysicalDeviceSurfaceFormatsKHR(list)");
        const VkSurfaceFormatKHR selected = chooseSurfaceFormat(formats);
        swapchainFormat = selected.format;

        if (capabilities.currentExtent.width != UINT32_MAX) {
            extent = capabilities.currentExtent;
        } else {
            extent.width = std::clamp(requestedWidth, capabilities.minImageExtent.width,
                                      capabilities.maxImageExtent.width);
            extent.height = std::clamp(requestedHeight, capabilities.minImageExtent.height,
                                       capabilities.maxImageExtent.height);
        }
        if (extent.width == 0 || extent.height == 0) throw std::runtime_error("Vulkan surface extent is zero");

        uint32_t imageCount = capabilities.minImageCount + 1;
        if (capabilities.maxImageCount > 0) imageCount = std::min(imageCount, capabilities.maxImageCount);
        VkCompositeAlphaFlagBitsKHR composite = VK_COMPOSITE_ALPHA_OPAQUE_BIT_KHR;
        if ((capabilities.supportedCompositeAlpha & composite) == 0) {
            const VkCompositeAlphaFlagsKHR flags = capabilities.supportedCompositeAlpha;
            for (VkCompositeAlphaFlagBitsKHR candidate : {
                VK_COMPOSITE_ALPHA_PRE_MULTIPLIED_BIT_KHR,
                VK_COMPOSITE_ALPHA_POST_MULTIPLIED_BIT_KHR,
                VK_COMPOSITE_ALPHA_INHERIT_BIT_KHR
            }) {
                if ((flags & candidate) != 0) { composite = candidate; break; }
            }
        }

        VkSwapchainCreateInfoKHR swapInfo{};
        swapInfo.sType = VK_STRUCTURE_TYPE_SWAPCHAIN_CREATE_INFO_KHR;
        swapInfo.surface = surface;
        swapInfo.minImageCount = imageCount;
        swapInfo.imageFormat = selected.format;
        swapInfo.imageColorSpace = selected.colorSpace;
        swapInfo.imageExtent = extent;
        swapInfo.imageArrayLayers = 1;
        swapInfo.imageUsage = VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT;
        swapInfo.imageSharingMode = VK_SHARING_MODE_EXCLUSIVE;
        swapInfo.preTransform = capabilities.currentTransform;
        swapInfo.compositeAlpha = composite;
        swapInfo.presentMode = VK_PRESENT_MODE_FIFO_KHR;
        swapInfo.clipped = VK_TRUE;
        requireVk(vkCreateSwapchainKHR(device, &swapInfo, nullptr, &swapchain), "vkCreateSwapchainKHR");

        uint32_t actualCount = 0;
        requireVk(vkGetSwapchainImagesKHR(device, swapchain, &actualCount, nullptr),
                  "vkGetSwapchainImagesKHR(count)");
        images.resize(actualCount);
        requireVk(vkGetSwapchainImagesKHR(device, swapchain, &actualCount, images.data()),
                  "vkGetSwapchainImagesKHR(list)");
        imageViews.reserve(actualCount);
        renderFinishedSemaphores.reserve(actualCount);
        VkSemaphoreCreateInfo presentSemaphoreInfo{};
        presentSemaphoreInfo.sType = VK_STRUCTURE_TYPE_SEMAPHORE_CREATE_INFO;
        for (uint32_t i = 0; i < actualCount; ++i) {
            VkSemaphore semaphore = VK_NULL_HANDLE;
            requireVk(vkCreateSemaphore(device, &presentSemaphoreInfo, nullptr, &semaphore),
                      "vkCreateSemaphore(present)");
            renderFinishedSemaphores.push_back(semaphore);
        }
        for (VkImage image : images) {
            VkImageViewCreateInfo viewInfo{};
            viewInfo.sType = VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO;
            viewInfo.image = image;
            viewInfo.viewType = VK_IMAGE_VIEW_TYPE_2D;
            viewInfo.format = swapchainFormat;
            viewInfo.components = { VK_COMPONENT_SWIZZLE_IDENTITY, VK_COMPONENT_SWIZZLE_IDENTITY,
                                    VK_COMPONENT_SWIZZLE_IDENTITY, VK_COMPONENT_SWIZZLE_IDENTITY };
            viewInfo.subresourceRange.aspectMask = VK_IMAGE_ASPECT_COLOR_BIT;
            viewInfo.subresourceRange.baseMipLevel = 0;
            viewInfo.subresourceRange.levelCount = 1;
            viewInfo.subresourceRange.baseArrayLayer = 0;
            viewInfo.subresourceRange.layerCount = 1;
            VkImageView view = VK_NULL_HANDLE;
            requireVk(vkCreateImageView(device, &viewInfo, nullptr, &view), "vkCreateImageView");
            imageViews.push_back(view);
        }

        VkAttachmentDescription color{};
        color.format = swapchainFormat;
        color.samples = VK_SAMPLE_COUNT_1_BIT;
        color.loadOp = VK_ATTACHMENT_LOAD_OP_CLEAR;
        color.storeOp = VK_ATTACHMENT_STORE_OP_STORE;
        color.stencilLoadOp = VK_ATTACHMENT_LOAD_OP_DONT_CARE;
        color.stencilStoreOp = VK_ATTACHMENT_STORE_OP_DONT_CARE;
        color.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;
        color.finalLayout = VK_IMAGE_LAYOUT_PRESENT_SRC_KHR;
        VkAttachmentReference colorRef{};
        colorRef.attachment = 0;
        colorRef.layout = VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL;
        VkSubpassDescription subpass{};
        subpass.pipelineBindPoint = VK_PIPELINE_BIND_POINT_GRAPHICS;
        subpass.colorAttachmentCount = 1;
        subpass.pColorAttachments = &colorRef;
        VkSubpassDependency dependency{};
        dependency.srcSubpass = VK_SUBPASS_EXTERNAL;
        dependency.dstSubpass = 0;
        dependency.srcStageMask = VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT;
        dependency.dstStageMask = VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT;
        dependency.dstAccessMask = VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT;
        VkRenderPassCreateInfo renderInfo{};
        renderInfo.sType = VK_STRUCTURE_TYPE_RENDER_PASS_CREATE_INFO;
        renderInfo.attachmentCount = 1;
        renderInfo.pAttachments = &color;
        renderInfo.subpassCount = 1;
        renderInfo.pSubpasses = &subpass;
        renderInfo.dependencyCount = 1;
        renderInfo.pDependencies = &dependency;
        requireVk(vkCreateRenderPass(device, &renderInfo, nullptr, &renderPass), "vkCreateRenderPass");

        VkShaderModule vertexShader = createShader(vertexCode);
        VkShaderModule fragmentShader = createShader(fragmentCode);
        try {
            VkPipelineShaderStageCreateInfo stages[2]{};
            stages[0].sType = VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO;
            stages[0].stage = VK_SHADER_STAGE_VERTEX_BIT;
            stages[0].module = vertexShader;
            stages[0].pName = "main";
            stages[1].sType = VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO;
            stages[1].stage = VK_SHADER_STAGE_FRAGMENT_BIT;
            stages[1].module = fragmentShader;
            stages[1].pName = "main";

            VkVertexInputBindingDescription binding{};
            binding.binding = 0;
            binding.stride = sizeof(float) * 4;
            binding.inputRate = VK_VERTEX_INPUT_RATE_VERTEX;
            VkVertexInputAttributeDescription attribute{};
            attribute.location = 0;
            attribute.binding = 0;
            attribute.format = VK_FORMAT_R32G32B32_SFLOAT;
            attribute.offset = 0;
            VkPipelineVertexInputStateCreateInfo vertexInput{};
            vertexInput.sType = VK_STRUCTURE_TYPE_PIPELINE_VERTEX_INPUT_STATE_CREATE_INFO;
            vertexInput.vertexBindingDescriptionCount = 1;
            vertexInput.pVertexBindingDescriptions = &binding;
            vertexInput.vertexAttributeDescriptionCount = 1;
            vertexInput.pVertexAttributeDescriptions = &attribute;

            VkPipelineInputAssemblyStateCreateInfo assembly{};
            assembly.sType = VK_STRUCTURE_TYPE_PIPELINE_INPUT_ASSEMBLY_STATE_CREATE_INFO;
            assembly.topology = VK_PRIMITIVE_TOPOLOGY_TRIANGLE_LIST;
            VkViewport viewport{0.0f, 0.0f, static_cast<float>(extent.width),
                                static_cast<float>(extent.height), 0.0f, 1.0f};
            VkRect2D scissor{{0, 0}, extent};
            VkPipelineViewportStateCreateInfo viewportState{};
            viewportState.sType = VK_STRUCTURE_TYPE_PIPELINE_VIEWPORT_STATE_CREATE_INFO;
            viewportState.viewportCount = 1;
            viewportState.pViewports = &viewport;
            viewportState.scissorCount = 1;
            viewportState.pScissors = &scissor;

            VkPipelineRasterizationStateCreateInfo raster{};
            raster.sType = VK_STRUCTURE_TYPE_PIPELINE_RASTERIZATION_STATE_CREATE_INFO;
            raster.polygonMode = VK_POLYGON_MODE_FILL;
            raster.cullMode = VK_CULL_MODE_NONE;
            raster.frontFace = VK_FRONT_FACE_COUNTER_CLOCKWISE;
            raster.lineWidth = 1.0f;
            VkPipelineMultisampleStateCreateInfo multisample{};
            multisample.sType = VK_STRUCTURE_TYPE_PIPELINE_MULTISAMPLE_STATE_CREATE_INFO;
            multisample.rasterizationSamples = VK_SAMPLE_COUNT_1_BIT;
            VkPipelineColorBlendAttachmentState blend{};
            blend.colorWriteMask = VK_COLOR_COMPONENT_R_BIT | VK_COLOR_COMPONENT_G_BIT |
                                   VK_COLOR_COMPONENT_B_BIT | VK_COLOR_COMPONENT_A_BIT;
            VkPipelineColorBlendStateCreateInfo blendState{};
            blendState.sType = VK_STRUCTURE_TYPE_PIPELINE_COLOR_BLEND_STATE_CREATE_INFO;
            blendState.attachmentCount = 1;
            blendState.pAttachments = &blend;

            VkPipelineLayoutCreateInfo layoutInfo{};
            layoutInfo.sType = VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO;
            requireVk(vkCreatePipelineLayout(device, &layoutInfo, nullptr, &pipelineLayout),
                      "vkCreatePipelineLayout");
            VkGraphicsPipelineCreateInfo pipelineInfo{};
            pipelineInfo.sType = VK_STRUCTURE_TYPE_GRAPHICS_PIPELINE_CREATE_INFO;
            pipelineInfo.stageCount = 2;
            pipelineInfo.pStages = stages;
            pipelineInfo.pVertexInputState = &vertexInput;
            pipelineInfo.pInputAssemblyState = &assembly;
            pipelineInfo.pViewportState = &viewportState;
            pipelineInfo.pRasterizationState = &raster;
            pipelineInfo.pMultisampleState = &multisample;
            pipelineInfo.pColorBlendState = &blendState;
            pipelineInfo.layout = pipelineLayout;
            pipelineInfo.renderPass = renderPass;
            pipelineInfo.subpass = 0;
            requireVk(vkCreateGraphicsPipelines(device, VK_NULL_HANDLE, 1, &pipelineInfo,
                                                nullptr, &graphicsPipeline),
                      "vkCreateGraphicsPipelines");
        } catch (...) {
            vkDestroyShaderModule(device, vertexShader, nullptr);
            vkDestroyShaderModule(device, fragmentShader, nullptr);
            throw;
        }
        vkDestroyShaderModule(device, vertexShader, nullptr);
        vkDestroyShaderModule(device, fragmentShader, nullptr);

        framebuffers.reserve(imageViews.size());
        for (VkImageView view : imageViews) {
            VkFramebufferCreateInfo framebufferInfo{};
            framebufferInfo.sType = VK_STRUCTURE_TYPE_FRAMEBUFFER_CREATE_INFO;
            framebufferInfo.renderPass = renderPass;
            framebufferInfo.attachmentCount = 1;
            framebufferInfo.pAttachments = &view;
            framebufferInfo.width = extent.width;
            framebufferInfo.height = extent.height;
            framebufferInfo.layers = 1;
            VkFramebuffer framebuffer = VK_NULL_HANDLE;
            requireVk(vkCreateFramebuffer(device, &framebufferInfo, nullptr, &framebuffer),
                      "vkCreateFramebuffer");
            framebuffers.push_back(framebuffer);
        }
    }

    void destroySwapchain() {
        if (device == VK_NULL_HANDLE) return;
        for (VkFramebuffer framebuffer : framebuffers) vkDestroyFramebuffer(device, framebuffer, nullptr);
        for (VkSemaphore semaphore : renderFinishedSemaphores) vkDestroySemaphore(device, semaphore, nullptr);
        renderFinishedSemaphores.clear();
        framebuffers.clear();
        if (graphicsPipeline != VK_NULL_HANDLE) vkDestroyPipeline(device, graphicsPipeline, nullptr);
        graphicsPipeline = VK_NULL_HANDLE;
        if (pipelineLayout != VK_NULL_HANDLE) vkDestroyPipelineLayout(device, pipelineLayout, nullptr);
        pipelineLayout = VK_NULL_HANDLE;
        if (renderPass != VK_NULL_HANDLE) vkDestroyRenderPass(device, renderPass, nullptr);
        renderPass = VK_NULL_HANDLE;
        for (VkImageView view : imageViews) vkDestroyImageView(device, view, nullptr);
        imageViews.clear();
        images.clear();
        if (swapchain != VK_NULL_HANDLE) vkDestroySwapchainKHR(device, swapchain, nullptr);
        swapchain = VK_NULL_HANDLE;
    }

    void initialize(uint32_t width, uint32_t height,
                    const std::vector<uint32_t>& vertexCode,
                    const std::vector<uint32_t>& fragmentCode,
                    const std::vector<uint32_t>& computeCode) {
        createInstanceAndSurface();
        createDevice();
        createStaticSphere();
        createComputePipeline(computeCode);
        VkCommandPoolCreateInfo poolInfo{};
        poolInfo.sType = VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO;
        poolInfo.flags = VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT;
        poolInfo.queueFamilyIndex = queueFamily;
        requireVk(vkCreateCommandPool(device, &poolInfo, nullptr, &commandPool), "vkCreateCommandPool");
        VkCommandBufferAllocateInfo commandInfo{};
        commandInfo.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO;
        commandInfo.commandPool = commandPool;
        commandInfo.level = VK_COMMAND_BUFFER_LEVEL_PRIMARY;
        commandInfo.commandBufferCount = 1;
        requireVk(vkAllocateCommandBuffers(device, &commandInfo, &commandBuffer),
                  "vkAllocateCommandBuffers");
        VkSemaphoreCreateInfo semaphoreInfo{};
        semaphoreInfo.sType = VK_STRUCTURE_TYPE_SEMAPHORE_CREATE_INFO;
        requireVk(vkCreateSemaphore(device, &semaphoreInfo, nullptr, &imageAvailable),
                  "vkCreateSemaphore(imageAvailable)");
        VkFenceCreateInfo fenceInfo{};
        fenceInfo.sType = VK_STRUCTURE_TYPE_FENCE_CREATE_INFO;
        fenceInfo.flags = VK_FENCE_CREATE_SIGNALED_BIT;
        requireVk(vkCreateFence(device, &fenceInfo, nullptr, &inFlight), "vkCreateFence");
        createSwapchain(width, height, vertexCode, fragmentCode);
        initialized = true;
    }

    void resize(uint32_t width, uint32_t height,
                const std::vector<uint32_t>& vertexCode,
                const std::vector<uint32_t>& fragmentCode) {
        if (width == 0 || height == 0) return;
        requireVk(vkDeviceWaitIdle(device), "vkDeviceWaitIdle(resize)");
        destroySwapchain();
        createSwapchain(width, height, vertexCode, fragmentCode);
    }

    bool render(float phase) {
        if (!initialized || swapchain == VK_NULL_HANDLE) return false;
        requireVk(vkWaitForFences(device, 1, &inFlight, VK_TRUE, UINT64_MAX), "vkWaitForFences");
        uint32_t imageIndex = 0;
        const VkResult acquire = vkAcquireNextImageKHR(device, swapchain, UINT64_MAX,
                                                        imageAvailable, VK_NULL_HANDLE, &imageIndex);
        if (acquire == VK_ERROR_OUT_OF_DATE_KHR) return false;
        requireVk(acquire, "vkAcquireNextImageKHR");
        requireVk(vkResetFences(device, 1, &inFlight), "vkResetFences");
        requireVk(vkResetCommandBuffer(commandBuffer, 0), "vkResetCommandBuffer");
        VkCommandBufferBeginInfo begin{};
        begin.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO;
        begin.flags = VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT;
        requireVk(vkBeginCommandBuffer(commandBuffer, &begin), "vkBeginCommandBuffer");

        vkCmdBindPipeline(commandBuffer, VK_PIPELINE_BIND_POINT_COMPUTE, computePipeline);
        vkCmdBindDescriptorSets(commandBuffer, VK_PIPELINE_BIND_POINT_COMPUTE,
                                computePipelineLayout, 0, 1, &computeDescriptorSet, 0, nullptr);
        struct ComputeParameters { uint32_t count; float phase; };
        const ComputeParameters parameters{vertexCount, phase};
        vkCmdPushConstants(commandBuffer, computePipelineLayout, VK_SHADER_STAGE_COMPUTE_BIT,
                           0, sizeof(ComputeParameters), &parameters);
        vkCmdDispatch(commandBuffer, (vertexCount + 63) / 64, 1, 1);

        VkBufferMemoryBarrier geometryBarrier{};
        geometryBarrier.sType = VK_STRUCTURE_TYPE_BUFFER_MEMORY_BARRIER;
        geometryBarrier.srcAccessMask = VK_ACCESS_SHADER_WRITE_BIT;
        geometryBarrier.dstAccessMask = VK_ACCESS_VERTEX_ATTRIBUTE_READ_BIT;
        geometryBarrier.srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
        geometryBarrier.dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
        geometryBarrier.buffer = vertexBuffer;
        geometryBarrier.offset = 0;
        geometryBarrier.size = VK_WHOLE_SIZE;
        vkCmdPipelineBarrier(commandBuffer,
                             VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,
                             VK_PIPELINE_STAGE_VERTEX_INPUT_BIT,
                             0, 0, nullptr, 1, &geometryBarrier, 0, nullptr);

        VkClearValue clear{};
        clear.color = {{0.012f, 0.020f, 0.038f, 1.0f}};
        VkRenderPassBeginInfo renderInfo{};
        renderInfo.sType = VK_STRUCTURE_TYPE_RENDER_PASS_BEGIN_INFO;
        renderInfo.renderPass = renderPass;
        renderInfo.framebuffer = framebuffers[imageIndex];
        renderInfo.renderArea = {{0, 0}, extent};
        renderInfo.clearValueCount = 1;
        renderInfo.pClearValues = &clear;
        vkCmdBeginRenderPass(commandBuffer, &renderInfo, VK_SUBPASS_CONTENTS_INLINE);
        vkCmdBindPipeline(commandBuffer, VK_PIPELINE_BIND_POINT_GRAPHICS, graphicsPipeline);
        const VkDeviceSize offset = 0;
        vkCmdBindVertexBuffers(commandBuffer, 0, 1, &vertexBuffer, &offset);
        vkCmdBindIndexBuffer(commandBuffer, indexBuffer, 0, VK_INDEX_TYPE_UINT32);
        vkCmdDrawIndexed(commandBuffer, indexCount, 1, 0, 0, 0);
        vkCmdEndRenderPass(commandBuffer);
        requireVk(vkEndCommandBuffer(commandBuffer), "vkEndCommandBuffer");

        const VkPipelineStageFlags waitStage = VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT;
        VkSubmitInfo submit{};
        submit.sType = VK_STRUCTURE_TYPE_SUBMIT_INFO;
        submit.waitSemaphoreCount = 1;
        submit.pWaitSemaphores = &imageAvailable;
        submit.pWaitDstStageMask = &waitStage;
        submit.commandBufferCount = 1;
        submit.pCommandBuffers = &commandBuffer;
        submit.signalSemaphoreCount = 1;
        const VkSemaphore presentSemaphore = renderFinishedSemaphores[imageIndex];
        submit.pSignalSemaphores = &presentSemaphore;
        requireVk(vkQueueSubmit(queue, 1, &submit, inFlight), "vkQueueSubmit");

        VkPresentInfoKHR present{};
        present.sType = VK_STRUCTURE_TYPE_PRESENT_INFO_KHR;
        present.waitSemaphoreCount = 1;
        present.pWaitSemaphores = &presentSemaphore;
        present.swapchainCount = 1;
        present.pSwapchains = &swapchain;
        present.pImageIndices = &imageIndex;
        const VkResult result = vkQueuePresentKHR(queue, &present);
        if (result == VK_ERROR_OUT_OF_DATE_KHR || result == VK_SUBOPTIMAL_KHR) return false;
        requireVk(result, "vkQueuePresentKHR");
        return true;
    }

    void destroy() {
        if (device != VK_NULL_HANDLE) vkDeviceWaitIdle(device);
        destroySwapchain();
        if (device != VK_NULL_HANDLE) {
            if (computePipeline != VK_NULL_HANDLE) vkDestroyPipeline(device, computePipeline, nullptr);
            if (computeDescriptorPool != VK_NULL_HANDLE) vkDestroyDescriptorPool(device, computeDescriptorPool, nullptr);
            if (computePipelineLayout != VK_NULL_HANDLE) vkDestroyPipelineLayout(device, computePipelineLayout, nullptr);
            if (computeDescriptorLayout != VK_NULL_HANDLE) vkDestroyDescriptorSetLayout(device, computeDescriptorLayout, nullptr);
            if (restBuffer != VK_NULL_HANDLE) vkDestroyBuffer(device, restBuffer, nullptr);
            if (restMemory != VK_NULL_HANDLE) vkFreeMemory(device, restMemory, nullptr);
            if (inFlight != VK_NULL_HANDLE) vkDestroyFence(device, inFlight, nullptr);
            if (imageAvailable != VK_NULL_HANDLE) vkDestroySemaphore(device, imageAvailable, nullptr);
            if (commandPool != VK_NULL_HANDLE) vkDestroyCommandPool(device, commandPool, nullptr);
            if (vertexBuffer != VK_NULL_HANDLE) vkDestroyBuffer(device, vertexBuffer, nullptr);
            if (vertexMemory != VK_NULL_HANDLE) vkFreeMemory(device, vertexMemory, nullptr);
            if (indexBuffer != VK_NULL_HANDLE) vkDestroyBuffer(device, indexBuffer, nullptr);
            if (indexMemory != VK_NULL_HANDLE) vkFreeMemory(device, indexMemory, nullptr);
            vkDestroyDevice(device, nullptr);
        }
        device = VK_NULL_HANDLE;
        if (surface != VK_NULL_HANDLE && instance != VK_NULL_HANDLE) {
            vkDestroySurfaceKHR(instance, surface, nullptr);
        }
        surface = VK_NULL_HANDLE;
        if (instance != VK_NULL_HANDLE) vkDestroyInstance(instance, nullptr);
        instance = VK_NULL_HANDLE;
        if (window != nullptr) ANativeWindow_release(window);
        window = nullptr;
        initialized = false;
    }

    ~VulkanOrbRenderer() { destroy(); }
};

void throwJava(JNIEnv* env, const std::string& message) {
    jclass exceptionClass = env->FindClass("java/lang/IllegalStateException");
    if (exceptionClass != nullptr) env->ThrowNew(exceptionClass, message.c_str());
}

} // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_com_bratai_assistant_graphics_render_vulkan_VulkanGraphicsRenderer_nativeCreate(
    JNIEnv* env, jobject, jobject surfaceObject, jbyteArray vertexBytes, jbyteArray fragmentBytes,
    jbyteArray computeBytes, jint width, jint height) {
    ANativeWindow* window = ANativeWindow_fromSurface(env, surfaceObject);
    if (window == nullptr) {
        throwJava(env, "ANativeWindow_fromSurface returned null");
        return 0;
    }
    auto* renderer = new VulkanOrbRenderer(window);
    try {
        const auto vertexCode = readSpirv(env, vertexBytes, "vertex");
        const auto fragmentCode = readSpirv(env, fragmentBytes, "fragment");
        const auto computeCode = readSpirv(env, computeBytes, "geometry compute");
        renderer->initialize(static_cast<uint32_t>(width), static_cast<uint32_t>(height),
                             vertexCode, fragmentCode, computeCode);
        return reinterpret_cast<jlong>(renderer);
    } catch (const std::exception& error) {
        renderer->destroy();
        delete renderer;
        throwJava(env, error.what());
        return 0;
    }
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_bratai_assistant_graphics_render_vulkan_VulkanGraphicsRenderer_nativeRender(
    JNIEnv* env, jobject, jlong handle, jfloat phase) {
    auto* renderer = reinterpret_cast<VulkanOrbRenderer*>(handle);
    if (renderer == nullptr) return JNI_FALSE;
    try {
        return renderer->render(phase) ? JNI_TRUE : JNI_FALSE;
    } catch (const std::exception& error) {
        throwJava(env, error.what());
        return JNI_FALSE;
    }
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_bratai_assistant_graphics_render_vulkan_VulkanGraphicsRenderer_nativeResize(
    JNIEnv* env, jobject, jlong handle, jbyteArray vertexBytes, jbyteArray fragmentBytes,
    jint width, jint height) {
    auto* renderer = reinterpret_cast<VulkanOrbRenderer*>(handle);
    if (renderer == nullptr) return JNI_FALSE;
    try {
        const auto vertexCode = readSpirv(env, vertexBytes, "vertex");
        const auto fragmentCode = readSpirv(env, fragmentBytes, "fragment");
        renderer->resize(static_cast<uint32_t>(width), static_cast<uint32_t>(height),
                         vertexCode, fragmentCode);
        return JNI_TRUE;
    } catch (const std::exception& error) {
        throwJava(env, error.what());
        return JNI_FALSE;
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_bratai_assistant_graphics_render_vulkan_VulkanGraphicsRenderer_nativeDestroy(
    JNIEnv*, jobject, jlong handle) {
    auto* renderer = reinterpret_cast<VulkanOrbRenderer*>(handle);
    if (renderer != nullptr) {
        renderer->destroy();
        delete renderer;
    }
}
