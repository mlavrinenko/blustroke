/* PCA10059 (nRF52840 Dongle) running Nordic's Open Bootloader.
 *
 * The MBR sits at 0x0 and hands control to the application at 0x1000, so the
 * vector table and everything the linker places in FLASH start there. The
 * bootloader and its settings pages occupy 0xE0000..0x100000 and must not be
 * linked into the image: an over-long image would be rejected or, worse,
 * overwrite the DFU settings that decide whether a valid application exists.
 *
 * The last two 4 KiB pages before the bootloader, 0xDE000..0xE0000, are the
 * bond store (firmware/src/store.rs, STORE_START/STORE_END). LENGTH stops the
 * image at 0xDE000 so the linker can never place code in a page the store
 * erases; the region and those constants are one decision in two files. The
 * dev-profile image nearly fills the region — only a few KiB spare — while
 * the release image is far smaller; a change that grows the unoptimized
 * image can overflow it.
 *
 * RAM is the full 256 KiB: the SDC/MPSL path links the controller into the
 * image and reserves its own RAM internally, so there is no SoftDevice region
 * to carve out here.
 */
MEMORY
{
  FLASH : ORIGIN = 0x00001000, LENGTH = 0x000DD000
  RAM   : ORIGIN = 0x20000000, LENGTH = 256K
}
