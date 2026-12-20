#pragma once

// Small bounded FIFO with one permanent owner thread. Intended for stateful
// streaming stages (Qwen codec): submit() is non-blocking with respect to the
// task itself but applies backpressure once max_in_flight tasks are outstanding.
#include <chrono>
#include <condition_variable>
#include <cstddef>
#include <deque>
#include <functional>
#include <memory>
#include <future>
#include <exception>
#include <mutex>
#include <thread>
#include <stdexcept>
#include <utility>

class BratBoundedSerialWorker {
public:
    explicit BratBoundedSerialWorker(std::size_t max_in_flight = 2)
        : max_in_flight_(max_in_flight == 0 ? 1 : max_in_flight),
          thread_([this] { run(); }) {}

    BratBoundedSerialWorker(const BratBoundedSerialWorker &) = delete;
    BratBoundedSerialWorker & operator=(const BratBoundedSerialWorker &) = delete;

    ~BratBoundedSerialWorker() { shutdown(); }

    bool submit(std::function<void()> task) {
        std::unique_lock<std::mutex> lock(mu_);
        cv_.wait(lock, [this] { return stopping_ || outstanding_ < max_in_flight_; });
        if (stopping_) return false;
        ++outstanding_;
        queue_.emplace_back(std::move(task));
        cv_.notify_all();
        return true;
    }

    template <typename Result>
    std::future<Result> submit_future(std::function<Result()> task) {
        auto result = std::make_shared<std::promise<Result>>();
        std::future<Result> ready = result->get_future();
        if (!submit([task = std::move(task), result]() mutable {
                try { result->set_value(task()); }
                catch (...) { result->set_exception(std::current_exception()); }
            })) {
            result->set_exception(std::make_exception_ptr(std::runtime_error("worker is stopping")));
        }
        return ready;
    }

    bool call(std::function<bool()> task) {
        auto result = std::make_shared<std::promise<bool>>();
        std::future<bool> ready = result->get_future();
        if (!submit([task = std::move(task), result]() mutable {
                try { result->set_value(task()); }
                catch (...) { result->set_value(false); }
            })) return false;
        return ready.get();
    }

    bool barrier() { return call([] { return true; }); }

    void shutdown() {
        {
            std::lock_guard<std::mutex> lock(mu_);
            if (stopping_) {
                // A concurrent/repeated shutdown still joins below.
            } else {
                stopping_ = true;
            }
        }
        cv_.notify_all();
        if (thread_.joinable()) thread_.join();
    }

    std::size_t outstanding() const {
        std::lock_guard<std::mutex> lock(mu_);
        return outstanding_;
    }

private:
    void run() {
        for (;;) {
            std::function<void()> task;
            {
                std::unique_lock<std::mutex> lock(mu_);
                cv_.wait(lock, [this] { return stopping_ || !queue_.empty(); });
                if (stopping_ && queue_.empty()) return;
                task = std::move(queue_.front());
                queue_.pop_front();
            }
            try { task(); } catch (...) {
                // Task owners must report their own failure state. The worker
                // remains alive so a failed decode cannot strand later barriers.
            }
            {
                std::lock_guard<std::mutex> lock(mu_);
                if (outstanding_ > 0) --outstanding_;
            }
            cv_.notify_all();
        }
    }

    const std::size_t max_in_flight_;
    mutable std::mutex mu_;
    std::condition_variable cv_;
    std::deque<std::function<void()>> queue_;
    std::thread thread_;
    std::size_t outstanding_ = 0;
    bool stopping_ = false;
};
