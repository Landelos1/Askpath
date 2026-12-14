// 统一下拉框的展开、方向键选择和焦点行为，避免各表单重复实现。
export function bindSelects(root) {
  root.querySelectorAll('[data-select]').forEach(field => {
    const trigger = field.querySelector('[role="combobox"]'), menu = field.querySelector('[role="listbox"]')
    const options = [...menu.querySelectorAll('[role="option"]')]
    let active = Math.max(0, options.findIndex(option => option.getAttribute('aria-selected') === 'true'))
    const highlight = index => {
      active = (index + options.length) % options.length
      options.forEach((option, i) => option.classList.toggle('highlighted', i === active))
      if (options[active]) {
        trigger.setAttribute('aria-activedescendant', options[active].id)
        options[active].scrollIntoView({ block: 'nearest' })
      }
    }
    const open = () => {
      root.querySelectorAll('[data-select]').forEach(other => { if (other !== field) closeSelect(other) })
      menu.hidden = false; trigger.setAttribute('aria-expanded', 'true')
      const bounds = trigger.getBoundingClientRect()
      const container = field.closest('.dialog-body')?.getBoundingClientRect()
      const bottom = Math.min(window.innerHeight - 16, container?.bottom || window.innerHeight - 16)
      const top = Math.max(16, container?.top || 16)
      const belowSpace = bottom - bounds.bottom - 10, aboveSpace = bounds.top - top - 10
      const above = belowSpace < 160 && aboveSpace > belowSpace
      field.classList.toggle('opens-up', above)
      menu.style.maxHeight = `${Math.min(256, Math.max(70, above ? aboveSpace : belowSpace))}px`
      if (options.length) highlight(active)
    }
    const choose = option => {
      field.querySelector('input').value = option.dataset.value
      field.querySelector(`[id="${field.id}-value"]`).textContent = option.querySelector('span').firstChild.textContent
      options.forEach(item => item.setAttribute('aria-selected', String(item === option)))
      trigger.classList.remove('placeholder'); closeSelect(field); trigger.focus()
      field.querySelector('input').dispatchEvent(new Event('change', { bubbles: true }))
    }
    trigger.addEventListener('click', () => menu.hidden ? open() : closeSelect(field))
    menu.addEventListener('pointerdown', event => event.preventDefault())
    trigger.addEventListener('keydown', event => {
      if (event.key === 'Escape' && !menu.hidden) { event.preventDefault(); event.stopPropagation(); closeSelect(field) }
      else if (event.key === 'Tab') closeSelect(field)
      else if (['ArrowDown', 'ArrowUp', 'Home', 'End'].includes(event.key)) {
        event.preventDefault()
        if (menu.hidden) open()
        else if (options.length) highlight(event.key === 'Home' ? 0 : event.key === 'End' ? options.length - 1 : active + (event.key === 'ArrowDown' ? 1 : -1))
      } else if (['Enter', ' '].includes(event.key) && !menu.hidden && options[active]) { event.preventDefault(); choose(options[active]) }
    })
    options.forEach((option, index) => {
      option.addEventListener('click', () => choose(option))
      option.addEventListener('pointermove', () => { active = index; options.forEach((item, i) => item.classList.toggle('highlighted', i === index)) })
    })
    field.addEventListener('focusout', event => { if (!field.contains(event.relatedTarget)) closeSelect(field) })
  })
}
function closeSelect(field) {
  field.querySelector('[role="listbox"]').hidden = true
  const trigger = field.querySelector('[role="combobox"]')
  trigger.setAttribute('aria-expanded', 'false'); trigger.removeAttribute('aria-activedescendant')
}
document.addEventListener('click', event => {
  document.querySelectorAll('[data-select]').forEach(field => { if (!field.contains(event.target)) closeSelect(field) })
})
// 长项目经历随内容扩展，通过整个弹窗滚动来阅读。
export function growTextarea(element) {
  element.style.height = 'auto'; element.style.height = `${element.scrollHeight + 2}px`
}
