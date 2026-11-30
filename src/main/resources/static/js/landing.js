(() => {
    const header = document.getElementById("siteHeader");
    const menuButton = document.getElementById("menuToggle");
    const navigation = document.getElementById("siteNav");

    const updateHeader = () => header.classList.toggle("scrolled", window.scrollY > 16);
    updateHeader();
    window.addEventListener("scroll", updateHeader, { passive: true });

    const closeMenu = () => {
        navigation.classList.remove("open");
        menuButton.setAttribute("aria-expanded", "false");
        menuButton.setAttribute("aria-label", "Open navigation");
    };

    menuButton.addEventListener("click", () => {
        const open = menuButton.getAttribute("aria-expanded") !== "true";
        navigation.classList.toggle("open", open);
        menuButton.setAttribute("aria-expanded", String(open));
        menuButton.setAttribute("aria-label", open ? "Close navigation" : "Open navigation");
    });

    navigation.querySelectorAll("a").forEach(link => link.addEventListener("click", closeMenu));
    document.addEventListener("keydown", event => {
        if (event.key === "Escape") {
            closeMenu();
            menuButton.focus();
        }
    });
    document.addEventListener("click", event => {
        if (!header.contains(event.target)) closeMenu();
    });
    window.matchMedia("(min-width: 901px)").addEventListener("change", event => {
        if (event.matches) closeMenu();
    });

    const reveals = document.querySelectorAll(".reveal");
    if ("IntersectionObserver" in window) {
        const observer = new IntersectionObserver(entries => {
            entries.forEach(entry => {
                if (entry.isIntersecting) {
                    entry.target.classList.add("visible");
                    observer.unobserve(entry.target);
                }
            });
        }, { threshold: 0.12, rootMargin: "0px 0px -35px" });
        reveals.forEach(element => observer.observe(element));
    } else {
        reveals.forEach(element => element.classList.add("visible"));
    }

    const questions = document.querySelectorAll(".faq-list details");
    questions.forEach(question => question.addEventListener("toggle", () => {
        if (!question.open) return;
        questions.forEach(other => {
            if (other !== question) other.open = false;
        });
    }));
})();
