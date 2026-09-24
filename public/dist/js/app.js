document.addEventListener('DOMContentLoaded', initUi);
document.addEventListener('livewire:navigated', initUi);

function initUi() {
    if (typeof Fancybox !== 'undefined') {
        Fancybox.bind('[data-fancybox]', {});
    }

    document.querySelectorAll('.hero-swiper').forEach(function (el) {
        if (typeof Swiper === 'undefined' || el.dataset.swiperReady) return;
        el.dataset.swiperReady = '1';
        new Swiper(el, {
            loop: true,
            autoplay: { delay: 4500 },
            pagination: { el: el.querySelector('.swiper-pagination'), clickable: true },
        });
    });
}

window.addEventListener('swal', event => {
    const data = event.detail[0] || event.detail || {};
    if (typeof Swal === 'undefined') return;
    Swal.fire({
        icon: data.icon || 'success',
        title: data.title || '',
        text: data.text || '',
        timer: data.timer || 1800,
        showConfirmButton: !data.timer,
    });
});
