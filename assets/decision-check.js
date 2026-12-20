document.querySelectorAll("[data-choice]").forEach((button) => {
  button.addEventListener("click", () => {
    const feedback = document.querySelector("[data-feedback]");
    const message = button.dataset.choice === "first"
      ? "Good first move: return the credential list as soon as it is ready, then show quota loading separately. Keep the health/auth check because it gives useful connection feedback. Measure again to see whether the duplicate validation check is still noticeable."
      : button.dataset.choice === "parallel"
        ? "Concurrency can reduce total wait for independent quota calls, but it still makes the dashboard wait for every quota result. It also increases simultaneous server/provider load. Consider it after the first screen no longer depends on those results."
        : "A shorter timeout changes how long failure takes, but it does not make a healthy slow call faster. Choose timeouts from measured normal latency and a clear failure budget, then test poor-network behavior."
    feedback.textContent = message;
  });
});
