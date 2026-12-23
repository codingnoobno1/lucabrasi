"use strict";
document.documentElement.classList.add("js");
document.addEventListener("DOMContentLoaded", () => {
  document
    .querySelectorAll(".tabs a.active")
    .forEach((link) => link.setAttribute("aria-current", "page"));
  const openLinkedSection = () => {
    const id = window.location.hash.slice(1);
    const target = id ? document.getElementById(id) : null;
    if (target?.tagName === "DETAILS") target.open = true;
    if (target)
      document.querySelectorAll(".tabs a[href^='#']").forEach((link) => {
        const selected = link.hash === window.location.hash;
        link.classList.toggle("active", selected);
        if (selected) link.setAttribute("aria-current", "location");
        else link.removeAttribute("aria-current");
      });
  };
  window.addEventListener("hashchange", openLinkedSection);
  openLinkedSection();
  document.querySelectorAll("[data-nav-toggle]").forEach((button) => {
    button.addEventListener("click", () => {
      const expanded = button.closest(".sidebar").classList.toggle("is-open");
      button.setAttribute("aria-expanded", String(expanded));
      button.textContent = expanded ? "Close menu" : "Menu";
    });
  });
  document.querySelectorAll(".sidebar").forEach((sidebar) => {
    if (!sidebar.querySelector("[data-nav-toggle]")) {
      const button = document.createElement("button");
      button.className = "sidebar-toggle";
      button.type = "button";
      button.textContent = "Menu";
      button.setAttribute("aria-expanded", "false");
      button.addEventListener("click", () =>
        button.setAttribute(
          "aria-expanded",
          String(sidebar.classList.toggle("is-open")),
        ),
      );
      sidebar.querySelector(".brand")?.append(button);
    }
  });
  document.querySelectorAll(".mobile-records").forEach((table) => {
    const headings = Array.from(table.querySelectorAll("thead th"), (cell) =>
      cell.textContent.trim(),
    );
    table.querySelectorAll("tbody tr").forEach((row) =>
      Array.from(row.children).forEach((cell, index) => {
        if (cell.tagName === "TD")
          cell.dataset.label = headings[index] || "Action";
      }),
    );
  });
  document.querySelectorAll("[data-table-filter]").forEach((input) => {
    input.addEventListener("input", () => {
      const table = document.getElementById(input.dataset.tableFilter);
      if (!table) return;
      const query = input.value.trim().toLocaleLowerCase();
      let count = 0;
      table.querySelectorAll("tbody tr").forEach((row) => {
        const match = row.textContent.toLocaleLowerCase().includes(query);
        row.hidden = !match;
        if (match) count++;
      });
      const feedback = document.querySelector(
        '[data-filter-feedback="' + table.id + '"]',
      );
      if (feedback)
        feedback.textContent = count + " matching rows on this page";
    });
  });
  document.querySelectorAll("form[data-confirm]").forEach((form) =>
    form.addEventListener("submit", (event) => {
      if (!window.confirm(form.dataset.confirm)) event.preventDefault();
    }),
  );
  const preview = document.querySelector("[data-message-preview]");
  document.querySelectorAll("textarea[data-json-editor]").forEach((source) => {
    const type = source.dataset.jsonEditor;
    let values;
    try {
      values = JSON.parse(source.value || "[]");
      if (!Array.isArray(values)) return;
      if (
        type === "sizes" &&
        !values.every((value) => typeof value === "string")
      )
        return;
      if (
        type !== "sizes" &&
        !values.every(
          (value) =>
            value &&
            typeof value === "object" &&
            !Array.isArray(value) &&
            typeof value[type === "colours" ? "name" : "label"] === "string" &&
            typeof value[type === "colours" ? "hex" : "value"] === "string",
        )
      )
        return;
    } catch {
      return;
    }
    const editor = document.createElement("div");
    source.after(editor);
    source.hidden = true;
    const sync = () => {
      source.value = JSON.stringify(values);
    };
    if (type === "sizes") {
      const label = document.createElement("label");
      label.className = "field";
      label.textContent = "Sizes, separated by commas";
      const input = document.createElement("input");
      input.type = "text";
      input.value = values.join(", ");
      input.placeholder = "6, 7, 8, 9 or S, M, L";
      input.addEventListener("input", () => {
        values = Array.from(
          new Set(
            input.value
              .split(",")
              .map((value) => value.trim())
              .filter(Boolean),
          ),
        );
        sync();
      });
      label.append(input);
      editor.append(label);
      return;
    }
    const rows = document.createElement("div");
    editor.append(rows);
    const render = () => {
      rows.replaceChildren();
      values.forEach((item, index) => {
        const row = document.createElement("div");
        row.className = "variant-row";
        const fields =
          type === "colours"
            ? [
                ["name", "Colour name"],
                ["hex", "Hex colour"],
              ]
            : [
                ["label", "Label"],
                ["value", "Value"],
              ];
        fields.forEach(([key, caption]) => {
          const label = document.createElement("label");
          label.className = "field";
          label.textContent = caption;
          const input = document.createElement("input");
          input.type = "text";
          input.value = item[key];
          if (key === "hex") input.pattern = "#([a-fA-F0-9]{3}|[a-fA-F0-9]{6})";
          input.addEventListener("input", () => {
            values[index] = { ...values[index], [key]: input.value };
            sync();
          });
          label.append(input);
          row.append(label);
        });
        const remove = document.createElement("button");
        remove.type = "button";
        remove.className = "btn btn-sm";
        remove.textContent = "Remove";
        remove.setAttribute(
          "aria-label",
          "Remove " + (item.name || item.label || "row"),
        );
        remove.addEventListener("click", () => {
          values.splice(index, 1);
          sync();
          render();
        });
        row.append(remove);
        rows.append(row);
      });
    };
    const add = document.createElement("button");
    add.type = "button";
    add.className = "btn btn-sm";
    add.textContent =
      type === "colours" ? "+ Add colour" : "+ Add specification";
    add.addEventListener("click", () => {
      values.push(
        type === "colours"
          ? { name: "", hex: "#000000" }
          : { label: "", value: "" },
      );
      sync();
      render();
      rows.lastElementChild?.querySelector("input")?.focus();
    });
    render();
    editor.append(add);
  });
  if (preview) {
    const subject = document.querySelector("[data-message-subject]");
    const message = document.querySelector("[data-message-body]");
    const update = () => {
      preview.textContent = subject.value + "\n\n" + message.value;
    };
    document.querySelectorAll("[data-message-template]").forEach((button) =>
      button.addEventListener("click", () => {
        subject.value = button.dataset.subject;
        message.value = button.dataset.message;
        update();
      }),
    );
    subject.addEventListener("input", update);
    message.addEventListener("input", update);
    update();
  }
  const discount = document.querySelector("[data-discount-preview]");
  if (discount) {
    const mrp = document.querySelector('input[name="mrp"]');
    const price = document.querySelector('input[name="price"]');
    const show = () => {
      const m = Number(mrp.value), p = Number(price.value);
      discount.textContent = m > 0 && p > 0
        ? p > m ? "Selling price is above MRP" : Math.round(((m - p) / m) * 1000) / 10 + "% off MRP"
        : "";
    };
    mrp.addEventListener("input", show);
    price.addEventListener("input", show);
    show();
  }
});
